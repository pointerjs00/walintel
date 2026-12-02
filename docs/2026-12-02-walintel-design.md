# WalIntel — design

## Porquê

O utilizador exporta do banco um Excel com os movimentos da conta (compras com cartão,
transferências, ordenado). Quer uma app Android, só para si, que organize esses movimentos por
categorias que ele define e lhe mostre métricas e dicas, para perceber **onde pode gastar menos e
onde pode gastar melhor**. Quer também wishlists: colar o link de um produto e ver o nome, o
preço, a loja e outros dados. Quer o design e as animações das apps mais modernas, e pediu que a
app seja «a melhor que pode ser», sem ter de seguir a forma como as outras apps dele foram feitas.

Não tem ideias fechadas sobre o que a app deve mostrar e deixou o planeamento comigo. Vai usá-la
e dizer o que melhorar, tirar ou acrescentar. Por isso **cada versão nova tem de chegar ao
telemóvel sem esforço** (atualizações dentro da app desde a primeira versão) e a app sai por
fases, cada uma instalável e útil por si.

## Objetivos

- Importar o Excel do banco no telemóvel (escolher o ficheiro, ou «Abrir com»/«Partilhar» →
  WalIntel) sem nunca duplicar movimentos.
- Categorias customizáveis (nome, ícone, cor, tipo) e categorização automática por regras. A app
  aprende uma regra quando o utilizador categoriza um movimento.
- Início e Análise com as métricas do esboço aprovado (ver «Métricas»).
- As nove dicas aprovadas (A–I, ver «Dicas»).
- Wishlists com produtos a partir de um link (nome, preço, loja, imagem, disponibilidade, …),
  histórico de preço e aviso quando baixa.
- O design e o movimento do Android atual: Material 3 Expressive, com animações por molas,
  transições partilhadas entre ecrãs e o gesto de voltar com pré-visualização.
- Atualizações dentro da app.

## Não-objetivos

- Play Store, outros utilizadores, contas, servidor, sincronização.
- Outros bancos ou formatos. O leitor fica isolado, para se juntar um mais tarde.
- iOS. Windows talvez mais tarde (ver «Ideias»).
- Ligação direta ao banco (Open Banking): precisa de um agregador licenciado e os dados sairiam
  do telemóvel.
- IA na nuvem para dicas ou pesquisa.

## Anti-objetivos (falha, mesmo que funcione)

- Dados bancários a sair do telemóvel sem o utilizador mandar. A única saída é a cópia de
  segurança que ele próprio exporta. Os pedidos às lojas da wishlist levam só o link do produto.
- Números errados: um movimento contado duas vezes, um reembolso de um amigo contado como
  rendimento, uma transferência entre contas próprias contada como gasto. Uma estatística errada
  destrói a confiança na app toda.
- Ter de categorizar tudo à mão todos os meses.
- Animações que engasgam ou atrasam: nada abaixo dos 60 fps num telemóvel de gama média, nenhuma
  animação bloqueia o toque e a app respeita a escala de animação do sistema (incluindo
  «Remover animações»).
- Uma wishlist que só funciona se a leitura automática funcionar (é a lição da plener): o
  preenchimento manual está sempre lá.

## Restrições e o que se sabe

### O ficheiro do banco

O extrato exportado pelo banco tem este formato:

- `.xlsx` com uma folha e células todas em texto (*shared strings*). As células vazias são
  omitidas no XML, por isso a posição de cada célula sai da referência (`G2`). O nome da folha
  tem o número da conta: não se usa nem se guarda.
- **Formato atual (12 colunas, com cabeçalho):** `Data Movimento | Data Valor | Descrição |
  Valor | Saldo após movimento | Tipo | Nome do Ordenante | NIB/IBAN/Conta do Ordenante | Nome
  do Beneficiário | Descritivo1 | Descritivo2 | Referencia`. As colunas 7–12 vêm quase sempre
  vazias e guardam-se quando vêm.
- **Formato antigo (6 colunas):** as seis primeiras, e pode vir sem cabeçalho. O formato já
  mudou uma vez, por isso as colunas reconhecem-se pelo nome quando há cabeçalho.
- Datas `dd/MM/aaaa` em texto. Por segurança, aceita-se também o número de série do Excel
  (`46355` = 29/11/2026).
- Valores em texto: `-9,00 €`, `12.345,67 €` (ponto nos milhares, vírgula decimal, espaço U+0020
  antes do `€`; aceitar também U+00A0). Guardam-se em cêntimos (`Long`).
- `Tipo` = `Débito`/`Crédito`, redundante com o sinal do valor.
- As linhas vêm da mais recente para a mais antiga. **A cadeia de saldos fecha:** saldo após (a
  mais antiga) + valor (a seguinte) = saldo após (a seguinte). Uma linha repetida pode
  quebrar um par.
- **Não há identificador do movimento** (`Referencia` vem vazia). Os ficheiros sobrepõem-se e um
  ficheiro pode ter linhas repetidas dentro de si (mesma data, descrição, valor e
  saldo). Um movimento identifica-se por datas + descrição + valor + saldo após. O saldo
  distingue duas compras iguais no mesmo dia.
- O banco escreve `?` no lugar das letras acentuadas nos nomes (`IN?S`). Na chave de duplicados
  só entram `[A-Z0-9]`, sem dobrar acentos, para `IN?S` e `INÊS` darem o mesmo.
- Um ficheiro pode ter passado pelo Excel (com `lastModifiedBy`) ou vir tal como o banco o gera:
  o leitor tem de aceitar qualquer `.xlsx` padrão (*shared strings*,
  *inline strings*, números) e dar uma mensagem clara com `.xls`, `.csv` ou outro ficheiro.
- **Padrões da descrição** (as descrições vêm cortadas, com o comerciante a cerca de 12
  caracteres):

  | Padrão | Significa |
  |---|---|
  | `COMPRA <comerciante> <nnnnnn/nn>` | compra com cartão (às vezes `MBWAY <x>` no lugar do comerciante) |
  | `IPS/R<ref>-<nome>` | transferência imediata recebida (de pessoas e de empresas) |
  | `Trf imediata <nome>`, `TRF …`, `Transferência …`, `TRANSF …`, `SEPA …` | transferência; o sentido vem do sinal |
  | `ORDENADOS -<empresa>` | ordenado |
  | `DD-<ref>-<credor>` | débito direto |
  | `LEVANT …` | levantamento |
  | `DEV …` | devolução |
  | `Com…` / `Comissão…` | comissão bancária |
  | o resto (`MB …`, `AFT`, …) | outro |

### Plataforma

- Só Android, com o APK instalado à mão. Assina-se sempre com a mesma chave, para que instalar
  por cima mantenha os dados.
- Os dados ficam só no telemóvel. `android:allowBackup="false"`: não vão para o Google sem o
  utilizador saber, e a cópia de segurança é a da app.
- **No PC:** Android Studio 2025.3 (traz o JDK 21 em `C:\Program Files\Android\Android Studio\jbr`)
  e o Android SDK com as plataformas 34–37 e os build-tools até à 36.1. O `java` do PATH é o
  1.8, por isso o Gradle tem de correr com o `JAVA_HOME` apontado para o JDK do Android Studio.
- **Versões estáveis à data** (a confirmar ao criar o projeto): AGP 9.5, Kotlin 2.4, Compose BOM
  2026.11.01, Compose Material3 1.5.0 (com o Material 3 Expressive estável), Navigation 3 1.2.

## Abordagens

1. **Kotlin + Jetpack Compose (escolhida).**
   - É o padrão das apps Android modernas, e o Material 3 Expressive (molas, formas que se
     transformam, componentes novos) chega primeiro ao Compose. No Flutter, as molas só entraram
     no `material_ui` em novembro de 2026.
   - A sensação nativa vem de graça: o deslizar, o gesto de voltar com pré-visualização, a
     vibração e o edge-to-edge.
   - As fases seguintes usam partes fundas do Android (ler as notificações do banco, widget,
     WorkManager, partilha, biometria) sem pontes.
   - Custo: o atualizador do player-iptv tem de ser reescrito, e os builds são mais lentos que
     no Flutter.
2. **Flutter (o plano anterior).** Reaproveitava o player-iptv e dá controlo total sobre cada
   pixel, mas imita os componentes e o movimento do Android em vez de os usar e atrasa-se em
   relação ao design atual da Google. Só valeria a pena se a app tivesse de correr também em iOS
   ou Windows.
3. **React Native/Expo (como o bet-intel).** Não traz vantagem numa app local e é o mais fraco
   a ler Excel e a animar gráficos com muitos pontos.

As apps anteriores do utilizador (o Fintel em Kotlin, a plener, o player-iptv) servem de
referência para *o que* aprendemos, não de molde para *como* se faz.

Peça a peça:

- **Dois módulos: `:core` (Kotlin puro, JVM) e `:app` (Android) (escolhida).** Toda a lógica dos
  números (ler o Excel, interpretar, regras, resumos, dicas) vive no `:core`, sem Android, com
  testes que correm em segundos. O `:app` tem a base de dados, os ecrãs e o sistema.
  Alternativas: um só módulo mistura a lógica com o Android e torna os testes lentos; os cinco
  módulos do Fintel são cerimónia a mais para uma app pessoal.
- **Room + Flow (escolhida)** em vez de SQLDelight. É o padrão da Google, as consultas ficam
  verificadas na compilação, tem migrações testáveis e *streams* que atualizam os ecrãs.
- **Hilt (escolhida)** em vez de injeção à mão. É o padrão, e liga-se ao ViewModel, ao
  WorkManager e aos testes.
- **Navigation 3 (escolhida).** É a navegação atual do Compose, com transições partilhadas e o
  gesto de voltar com pré-visualização.
- **DataStore** para as preferências.
- **Leitor do Excel próprio, com `java.util.zip` + SAX (escolhida)** em vez de Apache POI. O
  ficheiro é simples e o POI acrescenta mais de 10 MB e problemas de compatibilidade com o
  Android.
- **Gráficos próprios em `Canvas` (escolhida)** em vez de Vico. São poucos tipos (barras,
  linhas, calendário) e assim cada um anima exatamente como o resto da app.
- **Ícones Material Symbols Rounded (escolhida)** em vez de emoji. Ficam consistentes com o
  design, pintam-se com a cor da categoria e têm variante preenchida para o estado selecionado.
  Os emoji mudam de aspeto de telemóvel para telemóvel.
- **Testes no JVM (escolhida):** Robolectric para a Room e os ecrãs, Roborazzi para capturas de
  ecrã sem emulador. As capturas deixam rever o design a cada tarefa. Fica o emulador ou o
  telemóvel só para a verificação final de cada versão.
- **Links das lojas: lidos no telemóvel, em três degraus (escolhida).** Primeiro OkHttp com dados
  estruturados, depois uma WebView invisível e, por fim, o preenchimento manual. A plener mostrou
  que, a partir de um servidor com IP de datacenter, a Cloudflare bloqueia, e que a partir de uma
  ligação de casa a mesma loja respondia. O telemóvel tem IP de casa ou de rede móvel e, no
  limite, um browser real.
- **Dicas: regras calculadas no telemóvel (escolhida).** Com IA na nuvem, os dados sairiam do
  telemóvel.

## Decidido pelo utilizador

- A app é só para ele, com o APK instalado à mão, os dados só no telemóvel e só este formato de
  Excel.
- Aceitou as propostas de cópia de segurança para ficheiro, bloqueio com impressão digital,
  atualizações dentro da app e leitura dos links no telemóvel (com verificação de preços
  algumas vezes por dia).
- Quer todas as métricas do esboço (Início e Análise) e todas as dicas A–I.
- O resto do planeamento fica comigo. Vai dizendo o que mudar à medida que usar a app.
- Quer o design e as animações das apps mais modernas e a melhor app possível, sem seguir as
  outras apps. Aceitou trocar para Kotlin + Jetpack Compose.

## Chamadas minhas (a rever)

- Tudo o que está em «Abordagens».
- **Código em inglês; textos em português de Portugal.** Os nomes no código seguem as APIs do
  Android, e todos os textos vivem em `res/values/strings.xml`, com `<plurals>` para o singular e
  o plural certos. A app trata o utilizador por tu. As tabelas de formatação (meses, dias da
  semana, «Hoje», «Ontem») vivem em `:core` para se testarem no JVM.
- **Dinheiro em `Long` (cêntimos) e datas em `java.time.LocalDate`.**
- **Um só APK**: a app não tem código nativo, por isso não se separa por processador.
- `minSdk 28` (Android 9) e `compileSdk`/`targetSdk 37`.
- O repositório `pointerjs00/walintel` no GitHub é **público**, para o atualizador ler as
  releases sem token. Nenhum dado pessoal entra no repositório: os extratos reais ficam em
  `amostras_reais/` (ignorado) e as amostras de teste são sintéticas. Se o utilizador o preferir
  privado, as atualizações precisam de outro sítio para o APK.
- A app abre no mês do último movimento importado e não no mês do calendário. Os dados só estão
  tão frescos quanto a última importação, e as comparações «até ao mesmo dia» usam o dia do
  último movimento.
- **Um crédito numa categoria de despesa abate ao total dessa categoria** (devoluções, reembolsos
  de amigos, levantamentos de apostas), e um débito numa categoria de entrada abate à entrada.
  «Entrou» é só o que cai em categorias de entrada. As categorias neutras (ex.: transferências
  entre contas próprias) ficam fora das contas. Isto resolve os reembolsos e as apostas com um
  conceito só.
- Os movimentos por classificar contam pelo sinal (débito em «Saiu», crédito em «Entrou»). O
  Início mostra sempre «N por classificar», para não se confiar num número com buracos.
- Um movimento categorizado à mão nunca é mexido por uma regra.
- As regras aprendidas têm prioridade sobre as que vêm de origem. Dentro da mesma prioridade
  ganha o texto mais comprido (`UBER EATS` antes de `UBER`).
- A base de dados não é cifrada: a área privada da app no Android protege-a. A cópia de
  segurança que sai do telemóvel é cifrada com palavra-passe.
- Os limiares das dicas são os de «Dicas» e podem ser ajustados nas definições.
- No tema claro, Entrou, Saiu e aviso usam `#059669`, `#DC2626` e `#B45309`, para terem
  contraste sobre o branco. Os valores vivos (`#34D399`, `#F87171`, `#FBBF24`) ficam no tema escuro.

## A app

### Navegação

Barra de navegação flutuante (Material 3 Expressive) com **Início**, **Movimentos**, **Análise**
e **Wishlist** (cada fase acrescenta as suas). As definições abrem por um ícone no topo do
Início. Para importar há um botão no Início e em Movimentos e, a partir de qualquer app, «Abrir
com» ou «Partilhar» → WalIntel. O detalhe do movimento abre numa folha inferior. As categorias,
as regras e as definições abrem como ecrãs com transição partilhada e gesto de voltar com
pré-visualização.

```
┌──────────────────────────────┐
│ ‹   Dezembro 2026   ›     ⚙  │
│ Saldo da conta · a 29 nov    │
│ 4.312,40 €   (dígitos rolam) │
│ [Entrou] [Saiu] [Sobrou 41%] │
│ ▸ 3 por classificar          │
│ Ritmo do mês  ╱╱╱ (linha)    │
│ Por categoria ▬▬▬▬▬ │ média  │
│ 💡 dica                      │
│              [＋ Importar]   │
│  ( Início  Mov.  Anál.  Wish ) │
└──────────────────────────────┘
```

### Modelo de dados

| Entidade | Campos principais | Fase |
|---|---|---|
| Movimento | datas, descrição original, valor e saldo após (cêntimos), tipo de movimento, comerciante, contraparte, código, categoria, categoria manual (sim/não), nota, colunas extra, chave (única), ordem no dia, importação | 1 |
| Categoria | nome, ícone (Material Symbol), cor, tipo (despesa/entrada/neutra), ordem, arquivada, é apostas (sim/não) | 1 |
| Regra | texto, campo (comerciante/contraparte/descrição), tipo de movimento (opcional), categoria, prioridade, origem (omissão/aprendida/manual) | 1 |
| Importação | ficheiro, quando, lidas, novas, duplicadas, inválidas, de/até | 1 |
| Orçamento | categoria, limite mensal | 2 |
| Ligação | crédito ↔ despesa que paga (reembolso) | 2 |
| Fixo | comerciante, estado (confirmado/ignorado) | 2 |
| Lista, Produto, Oferta, Preço | ver «Wishlist» | 3 |

**Categorias de origem** (ícone Material Symbol):
- Despesa: Supermercado (`shopping_cart`), Refeições (`restaurant`), Roupa e ténis
  (`checkroom`), Transportes (`directions_car`), Subscrições (`autorenew`), Apostas (`casino`),
  Futebol (`sports_soccer`), Jogos e tecnologia (`sports_esports`), Lazer e saídas
  (`local_activity`), Saúde (`medication`), Casa e contas (`home`), Viagens (`flight`), Prendas
  (`redeem`), Dinheiro levantado (`local_atm`), Banco e comissões (`account_balance`), Outros
  (`category`).
- Entrada: Ordenado (`work`), Outras entradas (`savings`).
- Neutra: Transferências próprias (`sync_alt`).

### Métricas (fase 2; a fase 1 já tem saldo, Entrou/Saiu/Sobrou e Por categoria)

- **Saldo da conta:** o saldo após do último movimento (a última data, com a ordem no dia
  reconstruída pela cadeia de saldos), com a data desse movimento.
- **Entrou / Saiu / Sobrou / % poupado** no mês, segundo as regras de «Chamadas minhas».
  % poupado = Sobrou ÷ Entrou, e não aparece se Entrou = 0.
- **Ritmo do mês:** o gasto acumulado por dia deste mês (linha cheia) contra o do mês anterior
  (tracejado), com o texto «Dia D: gastaste X, Y% menos/mais do que em <mês> até ao mesmo dia».
  D é o dia do último movimento do mês.
- **Por categoria:** barras com o total do mês e um traço com a média dos 3 meses completos
  anteriores que tenham dados (sem histórico, não há traço). Tocar abre o detalhe da categoria
  (os movimentos e a evolução em 6 meses).
- **Onde gastas mais:** os 5 comerciantes do mês (por comerciante, ou por contraparte nas
  transferências), com total, visitas e média.
- **Pequenos gastos:** compras com |valor| ≤ 5,00 €, com o número e o total do mês e a projeção
  anual (média mensal dos 3 meses completos × 12).
- **Pagamentos fixos detetados:** um comerciante entra se aparecer em ≥ 3 meses distintos dos
  últimos 6, com no máximo um movimento por mês e valores a ±15% da mediana (um débito direto
  basta-lhe 2 meses seguidos). Custo mensal = mediana, custo anual = × 12. O utilizador confirma
  ou ignora cada candidato.
- **Reembolsos e devoluções:** o total do mês das entradas ligadas a despesas (reembolsos e
  devoluções) e quantas entradas sem categoria (tirando os ordenados) ainda estão por ligar.
- **Últimos 6 meses:** barras de Saiu com a linha de Entrou. Tocar num mês vai para esse mês.
- **Saldo ao longo do tempo:** uma linha com o saldo no fim de cada dia (sai de graça do saldo
  após).

### Dicas (fase 2)

Calculam-se ao importar e ao abrir. Aparecem no Início (a mais relevante) e numa lista em
Análise. Cada uma pode ser dispensada.

- **A. Alerta de ritmo:** para uma categoria de despesa com média ≥ 20 €, se o gasto até ao dia
  D passa o total do mês anterior inteiro ou a média de 3 meses: «Em Refeições já gastaste
  285 €, mais do que em todo o mês de novembro (240 €), e ainda faltam 13 dias.»
- **B. Pagamentos fixos:** a lista e o custo anual. Avisa quando o último valor sobe ≥ 3% em
  relação ao anterior.
- **C. Pequenos gastos:** o total e a projeção anual. O limiar ajusta-se.
- **D. Orçamentos:** um limite mensal por categoria, com a barra no Início e avisos aos 80% e aos
  100% (ao importar).
- **E. Reembolsos:** cada entrada por classificar que não seja ordenado (uma transferência, uma
  devolução de uma loja, um «MB CREDIT VOUCHER»…) pergunta «É reembolso de…?» (lista as despesas
  dos 30 dias anteriores, por proximidade de data) ou «É rendimento?». Uma entrada que já tenha
  categoria de despesa ou neutra (por regra ou à mão) mostra «Ligar a uma despesa». Ao ligar, o
  crédito herda a categoria da despesa e a despesa mostra «Pagaste 80 €, recebeste 60 € → a tua
  parte: 20 €».
- **F. Wishlist ligada à poupança:** «Ao teu ritmo de poupança, juntas isto em N semanas»
  (preço ÷ (média de Sobrou dos 3 meses ÷ 4,345); não aparece se a média ≤ 0) e «≈ N × o teu
  gasto médio numa ida a <a categoria de despesa mais frequente>».
- **G. Resumo do mês:** notificação no dia 1: «Novembro: entrou X, saiu Y, sobrou Z. Maior
  subida: Refeições (+38%).» Se o último movimento importado for anterior ao penúltimo dia do
  mês, diz antes «Importa o extrato para fechar novembro». Abre um ecrã de resumo animado.
- **H. Padrões por dia:** a média de Saiu por dia da semana (3 meses). Dica quando um dia vale
  ≥ 1,8 × a média dos outros: «Ao sábado gastas o dobro.» Mais um calendário do mês colorido
  pelo gasto diário.
- **I. Saldo das apostas:** nas categorias marcadas «apostas», o depositado (débitos), o
  levantado (créditos) e o líquido, por mês e desde sempre. O orçamento da categoria serve de
  limite.

### Wishlist (fase 3)

- **Lista:** nome, ícone, cor e ordem.
- **Produto:** nome, imagem (URL e cache em disco com Coil), notas, prioridade (1–3), preço-alvo
  opcional, estado (quero/comprado/desisti), data em que se adicionou e categoria (para a dica F
  e para ligar à compra).
- **Oferta** (um produto pode ter vários links, um por loja): URL, loja (nome bonito a partir do
  domínio), preço, preço antes (riscado), moeda, disponível, variante (texto), última leitura,
  erro da última leitura e modo (HTTP/WebView/manual).
- **Preço** (histórico): oferta, data, preço, disponível.
- **Adicionar:** colar o link (se a área de transferência tiver um URL, a app sugere-o),
  «Partilhar» a partir do browser ou da app da loja, ou preencher à mão.
- **Leitura (no telemóvel; o extrator vive no `:core`):**
  1. GET pelo OkHttp com cabeçalhos de browser móvel (User-Agent do Chrome para Android,
     `Accept-Language: pt-PT`). Segue redireções (links curtos) e lê no máximo 2 MB. Extrai do
     HTML (jsoup) pela ordem: JSON-LD (`Product`, `ProductGroup`, `@graph`; `offers` como
     `Offer` ou `AggregateOffer` → `price`/`lowPrice`, `priceCurrency`, `availability`, `image`,
     `brand`, `gtin`), microdata (`itemprop`), OpenGraph/meta (`og:title`, `og:image`,
     `product:price:amount`, `og:site_name`) e, por fim, seletores por loja numa tabela de
     configuração. Porta-se a lógica dos parsers da plener (`JsonLdProductParser.cs`,
     `PriceTextParser.cs`, `MicrodataProductParser.cs`, `HtmlPriceExtractor.cs`, em
     `~/Desktop/plener/src/PriceTracker.Infrastructure/Scraping/`). Inclui o que lá se
     aprendeu: o `AggregateOffer` aninhado da pccomponentes.pt e o JSON-LD falso da
     pccomponentes.com.
  2. Se o HTTP falhar (403/503, página de desafio ou sem preço), uma WebView invisível carrega a
     página como um browser real, espera até haver dados (máximo 15 s) e passa o HTML do DOM ao
     mesmo extrator.
  3. Se tudo falhar, abre o formulário com o que se conseguiu (a loja pelo domínio, o nome pelo
     título ou pelo URL) e o utilizador escreve o preço. O teclado aceita `109,99` (é o bug que
     a plener teve).
- **Verificação de preços:** WorkManager de 12 em 12 h, com rede, só pelo modo HTTP (a WebView
  não corre bem em segundo plano). As ofertas que precisam da WebView atualizam ao abrir a
  Wishlist ou ao puxar para atualizar, no máximo uma vez em cada 6 h. Os pedidos à mesma loja
  ficam espaçados 2–5 s. Há notificação quando o preço baixa (≥ 1 € ou ≥ 3%), quando fica
  abaixo do preço-alvo e quando o produto volta a ter stock.
- **Ecrãs:**
  - Wishlist: cartões das listas com o total e o número de produtos.
  - Lista: grelha com imagem, preço mais baixo, loja e seta ↓ quando baixou.
  - Produto: a imagem cresce do cartão para o topo (transição partilhada), ofertas por preço com
    a mais barata em destaque, gráfico do histórico, mínimo dos 90 dias, dica F, «Abrir na loja»
    e «Marcar como comprado». Ao marcar como comprado, procura nos 14 dias seguintes um débito
    nessa loja a ±10% do preço e liga-o.
- **Lojas para testar a leitura:** Worten, FNAC, PCDiga, PCComponentes.pt, Globaldata, Radio
  Popular, Amazon.es, Zalando, Nike, Adidas, Foot Locker, JD Sports, Sport Zone, Zara, El Corte
  Inglés e Decathlon. As páginas HTML de teste guardam-se em `core/src/test/resources/lojas/`.

### Proteção, cópias e polimento (fase 4)

- **Bloqueio** com a impressão digital, o rosto ou o PIN do telemóvel (`androidx.biometric`), ao
  abrir e ao voltar depois de mais de 1 minuto fora. Ligado por omissão e desligável.
- **Opções:** esconder o conteúdo nas «Recentes» (`FLAG_SECURE`) e modo discreto (valores em
  `•••` até tocar).
- **Cópia de segurança:** um ficheiro `.walintel` (zip com a base de dados e um manifesto com
  versão e data), cifrado com palavra-passe (AES-256-GCM, chave por PBKDF2 com 600 000
  iterações, tudo com `javax.crypto`). Exportar para onde o utilizador escolher (Downloads,
  Drive). Opcionalmente, uma cópia automática semanal para uma pasta escolhida, que guarda as 4
  últimas. Restaurar substitui tudo, depois de confirmar.
- O que não se recupera a partir do Excel são as categorias, as regras, as edições, as ligações
  e a wishlist. É isso que a cópia protege.
- **Baseline Profiles:** um módulo de *macrobenchmark* gera o perfil, para que o arranque e as
  primeiras animações já saiam fluidas na primeira utilização depois de cada atualização.

### Design visual

- **Base:** Material 3 Expressive (`MaterialExpressiveTheme`) com um esquema de cores próprio, e
  não as cores do papel de parede. A marca da app tem de ser consistente.
- **Tema escuro** por omissão, com tema claro disponível. Fundo `#0B0D12`; superfícies em 3
  níveis (`#12151C`, `#191D26`, `#222734`); texto `#F2F4F8` / `#9AA3B2`.
- **Marca:** gradiente violeta → ciano (`#7C6CFF` → `#4FD1E8`) nos botões principais, com um
  brilho suave. Entrou `#34D399`, Saiu `#F87171`, aviso `#FBBF24`. As categorias usam uma paleta
  de 12 cores.
- **Tipografia:** Space Grotesk nos números grandes e nos títulos, Inter no texto (as duas são
  fontes variáveis com licença OFL, incluídas na app). Os números usam algarismos tabulares.
- **Ícones:** Material Symbols Rounded; nos selecionados, a variante preenchida entra por
  cross-fade.
- **Formas:** os avatares das categorias e o indicador de carregamento usam as `MaterialShapes`
  do Expressive (o indicador transforma-se entre formas enquanto espera).
- **Movimento:**
  - Tudo usa as molas do `MaterialTheme.motionScheme` (expressive).
  - Os valores em euros rolam dígito a dígito até ao número novo.
  - As barras crescem em cascata e os gráficos desenham-se da esquerda para a direita.
  - A troca de mês desliza na horizontal (`AnimatedContent`) e também se faz com swipe.
  - O cartão da categoria cresce para o detalhe (transição partilhada do Navigation 3).
  - O gesto de voltar mostra o ecrã anterior antes de soltar (*predictive back*).
  - As linhas das listas entram, saem e reordenam-se com animação (`Modifier.animateItem`).
  - Os botões encolhem um pouco ao carregar e há vibração leve ao categorizar.
  - O ecrã de arranque tem o ícone animado (SplashScreen API).
- **Pormenores:** edge-to-edge, ícone adaptativo com versão monocromática (ícones temáticos do
  Android 13+).
- **Linguagem:** português de Portugal, tratando o utilizador por tu.

## Fases

Cada fase tem o seu plano em `docs/`, que só se escreve quando a anterior estiver instalada e o
utilizador tiver dado a sua opinião. Cada fase sai como uma versão instalável.

1. **Base, 0.1.x** (`docs/2026-12-02-walintel-plano-1-base.md`):
   - projeto, sistema de design e navegação;
   - importação (ficheiro e «Abrir com»), duplicados e interpretação das descrições;
   - Movimentos, com pesquisa, filtros e detalhe;
   - categorias e regras (de origem e aprendidas);
   - Início com saldo, Entrou/Saiu/Sobrou e Por categoria;
   - atualizações dentro da app, o APK assinado e testes automáticos no GitHub.
2. **Estatísticas e dicas, 0.2.x:**
   - Início completo e Análise;
   - dicas A–I com orçamentos, reembolsos e fixos;
   - notificação do resumo do mês.
3. **Wishlist, 0.3.x.**
4. **Proteção, cópias e polimento, 0.4.x.**
5. **Ideias**, abaixo, por ordem de valor. O utilizador escolhe quais entram.

## Ideias para depois

1. **Captura em tempo real pelas notificações da app do banco** (`NotificationListenerService`).
   Cada compra aparece logo como «provisória» e confirma-se quando se importa o Excel (casa-se
   por data ± 2 dias, valor e comerciante). Dá orçamentos e alertas na hora. Depende de a app do
   banco mandar uma notificação por compra e do formato do texto.
2. **Widget no ecrã principal (Glance):** saldo, gasto do mês e a categoria mais perto do limite.
3. **Contas a dividir:** marcas um jantar como «dividido por 4» e a app espera 3 transferências.
   Quando chega uma `IPS` com o nome de um amigo, liga-a sozinha e mostra quem falta pagar.
4. **Objetivos de poupança:** «Viagem, 800 € até junho», com o que é preciso pôr de lado por mês.
   Um produto da wishlist pode ligar-se a um objetivo.
5. **Previsão do saldo no fim do mês:** saldo atual − fixos que faltam − ritmo médio × dias que
   faltam.
6. **Calendário de pagamentos fixos:** o que sai nos próximos 30 dias e um lembrete antes das
   renovações anuais.
7. **Etiquetas por cima das categorias** («Viagem Porto», «Aniversário»), para saber quanto custou
   cada coisa.
8. **Retrospetiva do ano** («O teu 2026»): ecrãs animados em sequência com a maior loja, o mês
   mais caro, quanto se poupou e as apostas.
9. **Desafios e sequências:** «7 dias sem entregas», «mês com Refeições abaixo de 200 €».
10. **Inflação pessoal:** quanto custa em média uma ida ao supermercado agora e há um ano.
11. **Wishlist: período de reflexão.** Um produto fica «a pensar» N dias antes de passar a
    «podes comprar». Mais um alerta de promoções falsas (o preço subiu nas semanas antes do
    «desconto»).
12. **Wishlist: o mesmo produto noutras lojas**, procurado pelo EAN/GTIN (o que a plener tentou
    com pesquisa).
13. **Recibos e garantias:** fotografar a fatura e guardá-la com o movimento, com um lembrete do
    fim da garantia.
14. **Despesas para o IRS:** saúde, educação e habitação, com o total do ano para comparar com o
    e-fatura.
15. **Comparação ano a ano** por categoria.
16. **Versão para o PC** com Compose Multiplatform. O `:core` já é Kotlin puro; abriria a mesma
    cópia de segurança para ver os gráficos num ecrã grande.
17. **Perguntas em linguagem natural** («quanto gastei em Uber este ano?») com um modelo que corre
    no telemóvel. Só se houver modelos locais bons o suficiente, e nunca na nuvem.
18. **Ligação à bet-intel:** cruzar os depósitos e levantamentos do extrato com as apostas
    registadas lá.
19. **Mais bancos ou formatos** (CSV, outro banco), se um dia houver outra conta.
20. **Atalhos:** um mosaico nas definições rápidas «Importar extrato» e atalhos no ícone
    (adicionar um link à wishlist).

## Deixado ao construtor

- Disposição fina dos ecrãs, textos de interface (dentro do tom), afinação das molas (dentro do
  `motionScheme`), escolha dos ícones da grelha.
- A lista de regras de origem pode crescer (ver o plano 1, onde está a inicial).
- Pormenores do SQL e índices, desde que as consultas do Início respondam em < 50 ms com 10 000
  movimentos.
