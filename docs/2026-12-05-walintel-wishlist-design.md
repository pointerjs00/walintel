# WalIntel — design: Wishlist com preços de várias lojas (0.6.0)

Combinado na conversa de 2026-12-05. Substitui a secção «Wishlist (fase 3)» do design original
(`docs/2026-12-02-walintel-design.md`) onde as duas divergirem. O que não for contrariado aqui
continua a valer de lá: modelo de listas e produtos, dica F, avisos, ligar a compra ao débito.

## Porquê

O utilizador quer guardar produtos que pensa comprar e ver, para cada um, **uma lista de preços
de cada loja com o link para a página**, sempre atualizada. Exemplo dele: adiciona um teclado
pelo link da PCDiga e a app mostra o preço atual na Globaldata, PCComponentes, Amazon.es, FNAC,
Darty, Rádio Popular, Worten, etc. Pediu explicitamente que seja **consistente**: uma lista em
que pode confiar, não uma tentativa que falha em silêncio.

## O que se sabe (testes feitos em 2026-12-05)

Pedidos HTTP simples, com User-Agent de Chrome para Android, a pesquisar um teclado:

| Loja | Resultado |
|---|---|
| Amazon.es, Rádio Popular | resultados e preços no HTML |
| Darty, Worten | HTML chega; resultados vêm de um serviço de pesquisa (Algolia) |
| PCDiga, Globaldata | página abre; pesquisa montada no browser ou 404 |
| PCComponentes, FNAC | bloqueadas (Cloudflare / afins) |
| KuantoKusta | «Access Denied» (Akamai) em todas as páginas |

Conclusão: no telemóvel, sem browser real, metade das lojas não se lê; o KuantoKusta só com um
browser real. Ferramentas de terceiros leem o KuantoKusta com browser, e a página de cada
produto lá tem as ofertas por loja com preço e portes. **Não foi confirmado num browser real**
(este PC não tem Chrome) — é o primeiro passo do plano.

## Objetivos, não-objetivos, anti-objetivos

- **Objetivos**
  - Para cada produto, uma lista de ofertas (loja, preço, portes quando se sabem,
    disponibilidade, link, quando foi lida), atualizada várias vezes por dia **mesmo com o
    telemóvel desligado**.
  - Descobrir sozinho em que lojas o produto se vende, a partir de um link ou só do nome.
  - Falhas visíveis: cada oferta mostra há quanto tempo foi lida e se a última leitura falhou;
    uma loja que deixa de ler gera um aviso.
  - Avisos de descida de preço, preço-alvo e volta ao stock (limiares do design original).
- **Não-objetivos**
  - Lojas fora de Portugal/Espanha que vendem para PT; marketplaces de usados (OLX, Vinted).
  - Comprar pela app, cupões, cashback.
  - Usar a wishlist noutros aparelhos além deste telemóvel.
- **Anti-objetivos**
  - **Dados financeiros fora do telemóvel.** O servidor só conhece produtos, links e preços.
    Movimentos, saldos, categorias e pessoas nunca lhe chegam.
  - **Expor o Pi à internet.** Nada de portas abertas no router.
  - **Uma lista que parece completa mas está velha.** Um preço sem data ou um erro escondido é
    pior do que não mostrar nada.
  - **Depender de um só ponto frágil para tudo:** se o KuantoKusta falhar, as ofertas já
    conhecidas continuam a atualizar e colar um link continua a funcionar.

## Abordagens consideradas

1. **Só o telemóvel** (leitura HTTP + WebView invisível, KuantoKusta e/ou adaptadores por loja).
   Grátis e tudo local, mas metade das lojas só com a app aberta e falhas silenciosas. Rejeitada:
   não é consistente.
2. **Serviço pago sobre o Google Shopping** (SerpApi: 250 pesquisas/mês grátis, 25 $/mês por
   1000). Ninguém do lado do utilizador mantém nada, mas a cobertura das lojas portuguesas não
   está confirmada e o nome dos produtos vai para terceiros. Fica como alternativa se a 3 falhar.
3. **Servidor no Raspberry Pi 5 do utilizador** (8 GB, ligado 24 h, já com Docker), com Chrome
   real (Playwright) a partir da ligação de casa. **Escolhida pelo utilizador.**
4. **Ficheiros de produtos dos programas de afiliados** (Awin…). Dados oficiais, mas exige conta
   de afiliado aprovada loja a loja; improvável para uso pessoal. Rejeitada.

## Arquitetura

```
telemóvel (app)  ──HTTPS via Tailscale──►  Pi: walintel-server (Docker)
  Room: cópia da wishlist                     SQLite: listas, produtos, ofertas, preços, eventos
  WorkManager: sincroniza e notifica          Playwright/Chromium: leitura de páginas
  :core (extrator, DTOs)                      :core (o mesmo extrator, os mesmos DTOs)
```

- **O servidor é a fonte da verdade da wishlist.** A app guarda uma cópia (Room) só para mostrar
  sem rede e escreve sempre através do servidor. A leitura de páginas e a WebView invisível do
  design original saem do telemóvel: tudo o que lê lojas corre no Pi. *(Decisão minha: uma só
  fonte de verdade evita conflitos de sincronização; custa a wishlist não aceitar alterações sem
  o Pi.)*
- **Código:** novo módulo Gradle `:server` (Kotlin/JVM 21, Ktor, SQLite via JDBC, Playwright for
  Java). O `:core` ganha o pacote `pt.walintel.core.wishlist`: extrator de produto (JSON-LD,
  microdata, OpenGraph/meta, regras por loja), leitura de preços em texto (`109,99 €`,
  `1.299,00`), normalização de EAN/GTIN e MPN, nome da loja a partir do domínio, e os DTOs da API
  (kotlinx.serialization). Porta-se o que a `plener` aprendeu
  (`~/Desktop/plener/src/PriceTracker.Infrastructure/Scraping/`: `JsonLdProductParser.cs`,
  `MicrodataProductParser.cs`, `PriceTextParser.cs`, `HtmlPriceExtractor.cs`), não o código C#.
  O `:core` passa a depender de jsoup e kotlinx.serialization (continua sem Android).
- **Ligação:** o servidor tem o **seu próprio contentor Tailscale** (padrão «sidecar» da
  Tailscale: imagem `tailscale/tailscale`, `walintel-server` com
  `network_mode: service:tailscale`, `TS_SERVE_CONFIG` a servir HTTPS na porta 443 para o
  servidor). Aparece na tailnet como o aparelho `walintel`, em
  `https://walintel.<tailnet>.ts.net`, com certificado válido; a app fala HTTPS normal sem
  exceções de texto claro. Não publica portas no Pi e não depende de onde corre o Tailscale que o
  utilizador já tem no Pi (não se sabe se é no anfitrião ou em Docker). Instalação: gerar uma vez
  uma chave de autenticação na consola da Tailscale e pô-la no `.env` (`TS_AUTHKEY`); o estado do
  Tailscale fica num volume. O telemóvel usa a app Tailscale. Limitação a saber: o Android só tem
  uma VPN ativa de cada vez. *(Decisão minha.)*
- **Autenticação:** além da rede privada, um token gerado no primeiro arranque do servidor.
  O servidor escreve nos logs (`docker logs walintel-server`) uma ligação
  `walintel://servidor?url=…&token=…`; aberta no telemóvel, preenche as Definições. Também se
  pode escrever à mão em Definições → «Servidor da wishlist», que tem «Testar ligação». Um token
  fixo; para o trocar, `docker exec walintel-server walintel-server new-token` invalida o anterior
  e escreve a ligação nova. *(Decisão minha.)*
- **Instalação no Pi:** um `docker-compose.yml` no repositório (pasta `server/deploy/`) com os
  contentores `walintel-tailscale` e `walintel-server` (imagem arm64 com Chromium), um volume para
  a base de dados e outro para o estado do Tailscale, e um `.env.example`.
  A imagem é construída pelo GitHub Actions em cada tag e publicada no GHCR (pública; não tem
  dados). Atualizar = `docker compose pull && docker compose up -d`. O servidor expõe
  `GET /api/v1/info` (versão e versão da API); a app avisa se forem incompatíveis.
- **Cópias da base de dados:** o servidor faz `VACUUM INTO` diário para o volume e guarda 7.

## Como se encontram e leem os preços

1. **Ler a página de origem** (link colado ou partilhado): primeiro HTTP simples; se falhar
   (403/503, página de desafio, sem preço), Chromium via Playwright, espera por dados até 15 s.
   O mesmo extrator do `:core` tira nome, marca, imagem, preço, moeda, disponibilidade, **EAN**
   e **MPN**.
2. **Descobrir outras lojas** no KuantoKusta (com Chromium): pesquisa pelo EAN, depois pelo MPN,
   depois pelo nome; abre a página do produto e lê as ofertas (loja, preço, portes, link). Os
   links de redireção do KuantoKusta seguem-se até ao URL final da loja; guarda-se o URL da loja,
   não o do KuantoKusta.
3. **Confirmar cada oferta** lendo a página da loja: se o EAN (ou o MPN + marca) bater certo, a
   oferta entra como confirmada. Se não houver código para comparar, entra como «Parece o mesmo —
   confirma?» e só conta para o preço mais baixo depois de confirmada. Não há aceitação
   automática por semelhança de nome: a confirmação sem código é sempre do utilizador.
   *(Decisão minha: um falso «mais barato» estraga a confiança na lista.)* Ofertas recusadas não
   voltam a ser propostas.
4. **Lojas que o KuantoKusta não cobre:** o primeiro passo do plano mede a cobertura para as lojas
   desta lista (Globaldata, PCComponentes, PCDiga, Amazon.es, FNAC, Darty, Rádio Popular, Worten).
   Para cada uma que falte, um adaptador de pesquisa direto no servidor, pela mesma ordem
   EAN → MPN → nome. Se o KuantoKusta não se deixar ler de todo pelo Chromium do Pi, a descoberta
   faz-se só com adaptadores diretos para as 8 lojas e o resto do design mantém-se. O SerpApi
   (abordagem 2) só entra se o próprio Pi não conseguir ler a maioria das lojas, e isso volta ao
   utilizador antes de avançar. *(Decisão minha.)*
5. **Começar só pelo nome:** o servidor pesquisa no KuantoKusta e devolve até 10 resultados com
   imagem e preço; o utilizador escolhe um e segue o passo 2.
6. **Sempre possível à mão:** colar o link de outra loja num produto existente (passa pelo passo
   3) ou escrever o preço de uma oferta (modo manual; não é atualizada sozinha).

**Atualização:** cada oferta é lida de 6 em 6 h; a redescoberta no KuantoKusta corre uma vez por
semana por produto (lojas novas entram como propostas). Um pedido de cada vez por loja,
espaçados 2–5 s, no máximo uma página de Chromium aberta. Produtos «comprado» ou «desisti»
deixam de ser atualizados. «Atualizar agora» na app pede uma leitura imediata do produto.

**Saúde das lojas:** o servidor guarda o resultado de cada leitura. Uma loja com 3 falhas
seguidas em produtos diferentes gera um evento «A leitura da <loja> está a falhar desde <data>».
Definições → «Servidor da wishlist» mostra, por loja, a taxa de sucesso dos últimos 7 dias.

## Avisos

O servidor regista eventos (preço baixou ≥ 1 € ou ≥ 3%, ficou abaixo do preço-alvo, voltou a ter
stock, loja a falhar, oferta nova proposta). Os três primeiros avaliam-se **por produto**, sobre
o preço mais baixo das ofertas confirmadas e disponíveis (preço + portes conhecidos): «baixou»
compara com o último valor avisado; «abaixo do alvo» avisa uma vez ao cruzar; «voltou a ter
stock» é passar de nenhuma oferta confirmada disponível para pelo menos uma. *(Decisão minha:
por oferta dava avisos a mais.)* A app vai buscá-los com `GET /api/v1/events?since=`
num WorkManager de hora a hora (com rede) e ao abrir, e mostra as notificações ela própria.
Não há serviço de notificações extra nem app extra. Um aviso pode chegar até 1 h depois.

## App

- **Navegação:** a Wishlist passa a 4.º separador da barra (Início, Movimentos, Análise,
  Wishlist), ícone `favorite`.
- **Sem servidor configurado:** o separador explica o que é preciso (Pi, Tailscale, a ligação de
  emparelhamento) e leva às Definições.
- **Wishlist:** cartões das listas com o total (soma do preço mais baixo confirmado de cada
  produto «quero») e o número de produtos. Botão «Adicionar»: colar link (sugere o da área de
  transferência), pesquisar por nome. «Partilhar» → WalIntel a partir do browser ou da app da loja
  também adiciona.
- **Lista:** grelha com imagem, nome, preço mais baixo, loja e seta ↓ quando baixou nos últimos
  7 dias.
- **Produto:** imagem (transição partilhada), **tabela de ofertas ordenada por preço + portes**
  (portes desconhecidos contam como 0 e mostram «portes ?»), a mais barata em destaque; cada
  linha com loja, preço, disponibilidade, «há 3 h» e «Abrir na loja»; ofertas com erro mostram
  «Não consegui ler desde <data>» e ficam no fim; ofertas propostas numa secção «Confirma se é o
  mesmo» com Sim/Não. Por baixo: gráfico do histórico do preço mais baixo, mínimo dos 90 dias,
  dica F, «Adicionar outra loja», «Atualizar agora», «Marcar como comprado» / «Desisti».
- **Marcar como comprado:** procura, no telemóvel, nos 14 dias seguintes um débito nessa loja a
  ±10% do preço e liga-o (como no design original). A ligação fica só no telemóvel.
- **Sem rede até ao Pi:** mostra a cópia com «Atualizado há N h»; adicionar e editar ficam
  desativados com a razão. Um link recebido por «Partilhar» sem ligação ao Pi não fica em fila:
  a folha diz «Sem ligação ao servidor» e oferece «Tentar outra vez». *(Decisão minha.)*

## Dados

- **Servidor:** `list(id, name, icon, color, position)`, `product(id, listId, name, brand, ean,
  mpn, imageUrl, notes, priority 1–3, targetPriceCents?, status quero/comprado/desisti,
  categoryKey?, createdAt)`, `offer(id, productId, url, store, priceCents?, previousPriceCents?,
  shippingCents?, currency, available?, variant?, state confirmada/proposta/recusada,
  source origem/kuantokusta/adaptador/manual, mode http/browser/manual, lastReadAt, lastError?)`,
  `price(offerId, at, priceCents, available)`, `read_log(store, at, ok, error?)`,
  `event(id, at, type, productId?, offerId?, payload)`. Dinheiro em cêntimos (`Long`), como no
  resto do projeto.
- **Telemóvel:** tabelas Room espelho (sem `read_log`) mais a ligação compra ↔ movimento.
  `categoryKey` é a chave da categoria do telemóvel, opaca para o servidor.

## Restrições

- Testes de extração com páginas HTML guardadas em `core/src/test/resources/lojas/` (páginas
  públicas de produtos; nenhum dado pessoal).
- O CI passa a correr também `:server:test`. Os testes do servidor não abrem browsers nem rede:
  a leitura por Playwright fica atrás de uma interface com uma implementação falsa nos testes.
- Versão 0.6.0 da app e do servidor (a mesma tag).
- O README deixa de dizer «não tem servidor»: passa a explicar que os dados financeiros continuam
  só no telemóvel e que a wishlist usa um servidor opcional do próprio utilizador.

## O que fica para o plano

- A medição da cobertura do KuantoKusta e se é preciso algum adaptador direto (passo 4).
- Bibliotecas exatas e versões (Ktor, sqlite-jdbc, Playwright, imagem base arm64), esquema SQL,
  rotas da API além das nomeadas, e a ordem das tarefas.
- Textos exatos dos ecrãs que este documento não fixa.
