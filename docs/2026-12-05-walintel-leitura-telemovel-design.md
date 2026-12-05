# Ler no telemóvel os preços das lojas que bloqueiam o servidor — desenho

Aprovado pelo utilizador a 2026-12-05 («Sim» ao desenho resumido na conversa). Versão 0.7.0.

## Porquê

A FNAC, a Darty (e a pesquisa da PCDiga) bloqueiam qualquer leitura automática a partir do Pi.
O utilizador quer preços atualizados também nessas lojas, com o menor esforço possível. Contornar
as proteções das lojas está fora de questão; o que se faz é aproveitar visitas reais, feitas pelo
utilizador no telemóvel, e reduzir o esforço a um toque.

## Objetivos

1. Em cada oferta que o servidor não consegue ler, um botão «Atualizar» que abre a página da loja
   dentro da app, à vista, lê o preço e a disponibilidade e envia-os para o servidor.
2. No topo do separador Wishlist, um aviso «N preços por confirmar · Atualizar» que abre essas
   páginas uma a uma, com progresso, sem ter de ir produto a produto.
3. Um widget no ecrã principal com o mesmo aviso e o mesmo botão.
4. «Partilhar → WalIntel» de uma página de produto que já está na wishlist atualiza o preço dessa
   oferta (hoje só adiciona produtos).
5. Uma notificação, no máximo uma por dia, quando há preços por confirmar; desligável nas
   Definições.

## Não-objetivos e anti-objetivos

- **Nada automático em segundo plano.** A página carrega sempre à vista do utilizador, depois de
  um toque dele. Sem `WebView` escondido, sem leituras agendadas no telemóvel.
- **Nada de disfarce.** O `WebView` mantém o User-Agent e as definições por omissão; não se
  escondem sinais de automação nem se usam proxies. Se a loja pedir uma verificação, quem a
  resolve é o utilizador.
- Feeds de afiliados, extensão para o PC e serviços pagos ficam de fora.

## Abordagens consideradas

- **A. A app envia a página inteira (HTML) ao servidor, que a lê.** Um só sítio a ler páginas, mas
  envia 0,5–2 MB por oferta pela rede móvel, e a app teria de ler na mesma para saber quando a
  página já tem preço.
- **B. A app lê a página com o mesmo extrator de `:core` e envia só o resultado (escolhida).** O
  extrator já é partilhado (`extractProduct`), a app precisa dele de qualquer forma para saber
  quando avançar, e o pedido tem poucos bytes. O servidor continua a decidir se a página é do mesmo
  produto (`matchProduct`) e a gravar histórico e avisos como numa leitura dele.
- **C. Ler em segundo plano no telemóvel.** Rejeitada: seria contornar o bloqueio da loja, arrisca o
  acesso normal do utilizador às lojas, e o Android mata trabalho em segundo plano sem avisar.

## Desenho

### Regras (em `:core`, partilhadas)

- Novo `ReadMode.PHONE`. Uma oferta lida no telemóvel fica com `mode = PHONE`.
- **Validade:** uma leitura `PHONE` conta como fresca durante **3 dias** (`PHONE_FRESH_MS`).
  _Decisão minha:_ as outras ficam com as 24 h de hoje; 3 dias equilibra preços úteis com um
  toque de vez em quando.
- **Precisa do telemóvel** (`needsPhone`): oferta `CONFIRMED` com `mode = PHONE`, ou com
  `mode` HTTP/BROWSER e `lastError != null`. As ofertas `MANUAL` também mostram «Atualizar»
  (passam a `PHONE` se a leitura funcionar), mas não entram em «por confirmar».
- **Por confirmar** (`phoneReadDue`): produto `WANT`, oferta `needsPhone`, e
  - `PHONE` com última leitura boa há mais de 3 dias; ou
  - HTTP/BROWSER a falhar e sem leitura boa nas últimas 24 h (já não conta para o mais barato).
- `API_VERSION` passa a **2** (há um valor novo de `ReadMode` e um pedido novo); app e servidor
  0.7.0 andam juntos, e a mensagem «Atualiza o servidor» que já existe trata o desencontro.

### Servidor

- `POST /api/v1/offers/{id}/phone-read` com `PhoneReadRequest` (URL final, nome, marca, preço,
  moeda, disponibilidade, EAN, MPN). Preço tem de ser > 0. Se o produto for claramente outro
  (`Match.DIFFERENT`), responde 422 «Esta página é de outro produto» e não grava nada. Senão
  grava a leitura com `mode = PHONE` (histórico de preço, ↓, eventos de descida/alvo/stock) e
  responde com a oferta.
- O agendador e «Atualizar agora» deixam de ler ofertas `PHONE` (como já fazem com `MANUAL`):
  o Pi não volta a bater numa loja que o bloqueia por cada oferta que o telemóvel já lê.

### App

- **Ecrã «Atualizar preços»** (rota com a lista de ofertas): `WebView` à vista, barra de topo
  «2 de 3 · FNAC», barra de progresso, botão «Saltar».
  - Depois de a página carregar, e de 1,5 em 1,5 s, lê o HTML (`outerHTML`) e corre
    `extractProduct`. Com preço → envia ao servidor → passa à seguinte.
  - Página de desafio (`isChallengePage`) → mostra «Resolve a verificação da loja para
    continuar» e não conta o tempo até a página mudar (máximo 2 minutos).
  - Sem preço ao fim de **20 s** → «Não consegui ler o preço» com «Escrever preço» (o preço à mão
    que já existe) e «Saltar».
  - Resposta 422 → «Esta página é de outro produto» e «Saltar».
  - No fim: resumo «2 atualizados · 1 falhou», «Fechar».
  - Cookies do `WebView` persistem (o aviso de cookies da loja só se aceita uma vez).
- **Oferta (`OfferRow`)**: botão «Atualizar» quando `needsPhone`; abre o ecrã com essa oferta.
- **Separador Wishlist**: aviso no topo «%d preços por confirmar · Atualizar» (1 → «1 preço por
  confirmar»), escondido com 0; abre o ecrã com todas, ordenadas por loja.
- **Partilhar**: um link partilhado cujo `canonicalOfferUrl` coincide com uma oferta não
  rejeitada abre o ecrã só com essa oferta; senão, o fluxo de adicionar de hoje.
- **Widget** (AppWidget clássico, sem bibliotecas novas): «%d preços por confirmar» e
  «Atualizar», ou «Preços em dia». Toque abre o ecrã. Atualiza-se depois de cada sincronização e
  de cada leitura.
- **Notificação**: o trabalho de sincronização de hora a hora avisa «%d preços por confirmar» se
  houver algum e a última notificação deste tipo tiver mais de 24 h; toque abre o ecrã.
  Interruptor «Lembrar preços por confirmar» (ligado por omissão) no ecrã do servidor da wishlist.

## Riscos conhecidos

- Não dá para testar neste PC se a FNAC e a Darty carregam bem num `WebView` de telemóvel; só se
  sabe no telemóvel do utilizador. Se a loja mostrar verificação, resolve-a o utilizador; se a
  página não tiver dados legíveis, fica o «Escrever preço».
- A página pode estar noutra variante ou noutro produto (redireção): o servidor recusa com 422.

## Deixado a quem constrói

Layout exato do ecrã e do widget dentro do estilo da app; nomes internos; como o `WebView` se
isola para os testes (Robolectric não carrega páginas: a lógica de leitura vive numa classe pura
testável e o ecrã recebe-a).
