# Wishlist com preços de várias lojas — plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Wishlist em que cada produto tem a lista de preços de várias lojas, com links, lida e
atualizada por um servidor no Raspberry Pi do utilizador e mostrada pela app (0.6.0).

**Architecture:**
- `:core` ganha `pt.walintel.core.wishlist`: extrator de páginas de produto, preços, EAN/MPN,
  comparação de produtos, regras de avisos e de saúde das lojas, e os DTOs da API. Tudo puro e
  testado com páginas HTML guardadas.
- Novo módulo `:server` (Kotlin/JVM, Ktor, SQLite, Playwright): guarda a wishlist, descobre
  ofertas no KuantoKusta (e em adaptadores diretos se preciso), lê preços de 6 em 6 h, regista
  eventos. Corre em Docker no Pi, atrás de um contentor Tailscale próprio.
- `:app` ganha um espelho Room da wishlist, um cliente da API, sincronização e avisos por
  WorkManager, o 4.º separador e as Definições do servidor.

**Tech Stack:** Kotlin 2.4, JVM 21, Ktor (servidor e testes), sqlite-jdbc, Playwright for Java,
OkHttp, jsoup, kotlinx.serialization, Jetpack Compose + Material3 1.5.0, Room, WorkManager,
Hilt, Coil 3, Robolectric e Roborazzi, Docker (arm64), GitHub Actions.

**Spec:** `docs/2026-12-05-walintel-wishlist-design.md` (e, onde não contrariar, a secção
«Wishlist (fase 3)» e a dica F de `docs/2026-12-02-walintel-design.md`).

## Global Constraints

- **Dados financeiros nunca chegam ao servidor.** O servidor só recebe listas, produtos, links,
  preços-alvo, notas e estados. A ligação compra ↔ movimento e a dica F calculam-se no telemóvel.
- **Dinheiro em cêntimos (`Long`)**, como no resto do projeto. Moeda por omissão `EUR`.
- **API:** prefixo `/api/v1`, `API_VERSION = 1`. `GET /api/v1/info` é o único pedido sem token;
  todos os outros exigem `Authorization: Bearer <token>` e respondem 401 sem ele.
- **Servidor:** escuta só em `127.0.0.1:${WALINTEL_PORT:-8787}`; dados em `${WALINTEL_DATA:-/data}`
  (`walintel.db`, `token`, `backups/`). Cópia `VACUUM INTO` diária, guarda as 7 mais recentes.
- **Leitura:** primeiro HTTP (OkHttp, User-Agent de Chrome para Android, `Accept-Language:
  pt-PT,pt;q=0.9`, segue redireções, lê no máximo 2 MB); se falhar (código ≠ 2xx, página de
  desafio, ou sem preço), Chromium via Playwright, espera por dados no máximo 15 s.
  Página de desafio = HTML com «Just a moment», `cf-chl`, `captcha-delivery`, `Access Denied`
  ou `datadome`.
- **Ritmo:** cada oferta é lida de 6 em 6 h; redescoberta semanal por produto; um pedido de
  cada vez por loja, espaçados 2–5 s (aleatório); no máximo uma página de Chromium aberta.
  Produtos `BOUGHT` ou `GAVE_UP` não são lidos.
- **Avisos (por produto, sobre o mais barato confirmado e disponível, preço + portes
  conhecidos):** baixou ≥ 100 cêntimos ou ≥ 3% face à referência; abaixo do preço-alvo (uma vez
  ao cruzar); voltou a ter stock. Loja a falhar: 3 falhas seguidas em 3 produtos diferentes.
- **Confirmação:** oferta só conta para o mais barato se `CONFIRMED`. Sem código comparável
  fica `PROPOSED` até o utilizador decidir; `REJECTED` nunca volta a ser proposta (mesmo URL
  canónico).
- **Testes sem rede nem browser:** os testes de `:core` e `:server` usam HTML guardado e
  implementações falsas de `PageFetcher`. Páginas guardadas só de produtos públicos, em
  `core/src/test/resources/lojas/` e `server/src/test/resources/kuantokusta/`.
- **Gate:** `JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew -q :core:test
  :server:test :app:testDebugUnitTest :app:lintDebug` sem falhas e sem `Error:` em
  `app/build/reports/lint-results-debug.txt`.
- **Versões de bibliotecas novas:** a última estável no Maven Central no momento, no
  `gradle/libs.versions.toml`. A imagem base do servidor tem de usar a mesma versão do Playwright
  que a dependência Java.
- **App:** versão `0.6.0`, `versionCode = 8`. Base de dados Room `version = 4` com
  `AutoMigration(from = 3, to = 4)` (só tabelas novas).
- **Textos:** pt-PT, a tratar por tu, em `strings.xml`. Fixos:
  - separador «Wishlist» (ícone `favorite`);
  - «Adicionar», «Colar link», «Pesquisar por nome», «Nova lista»;
  - «%1$d produtos · %2$s» / «1 produto · %2$s»;
  - «Lojas»; «portes ?»; «+ %s portes»; «Esgotado»; «há %s»; «Abrir na loja»;
  - «Não consegui ler desde %s»;
  - «Confirma se é o mesmo»; «É o mesmo»; «Não é»;
  - «Adicionar outra loja»; «Atualizar agora»; «Marcar como comprado»; «Desisti»;
  - «Mínimo dos 90 dias: %s»; «O histórico precisa de ligação ao servidor»;
  - «A procurar noutras lojas…»;
  - «Atualizado há %s»; «Sem ligação ao servidor»; «Tentar outra vez»;
  - «Servidor da wishlist»; «Endereço»; «Código»; «Testar ligação»; «Ligado · servidor %s»;
    «Código errado»; «Versão do servidor incompatível — atualiza o %s»;
  - «Configura o servidor da wishlist» (estado sem servidor) e o texto de ajuda:
    «A wishlist usa um servidor teu (por exemplo um Raspberry Pi) ligado pelo Tailscale. Abre a
    ligação que o servidor escreve nos registos, ou preenche o endereço e o código nas
    Definições.»;
  - avisos: «%1$s baixou para %2$s na %3$s»; «%1$s está abaixo do teu preço-alvo: %2$s na %3$s»;
    «%1$s voltou a ter stock na %2$s»; «A leitura da %1$s está a falhar desde %2$s»;
    «Encontrei %1$s na %2$s. Confirma se é o mesmo.»;
  - dica F: «Ao teu ritmo de poupança, juntas isto em %d semanas» / «… em 1 semana»;
    «≈ %1$s × o teu gasto médio numa ida a %2$s»;
  - compra ligada: «Comprado: %1$s a %2$s».
- **Dados de teste e docs:** inventados. Nunca o nome «João»; usar «Loja Exemplo», «Teclado
  Exemplo K1» e afins. Nunca abrir `descarga.xls`, `*.xls` reais ou `amostras_reais/`.
- **Commits:** autor «João Sousa» `278809396+pointerjs00@users.noreply.github.com`, com o
  trailer `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Nada é enviado para o
  GitHub durante o plano.

## Review Focus

1. **Servidor inacessível ou token errado a meio do uso** — a app mostra o estado certo («Sem
   ligação ao servidor» / «Código errado»), mantém a cópia e nunca fecha. Teste na Task 9 e 11.
2. **Página 200 que é um desafio anti-bot, ou sem preço** — conta como falha (nunca preço 0); a
   oferta guarda o último preço e o erro. Teste na Task 5.
3. **Variante parecida sem código** (teclado PT vs ES, só o nome igual) — fica `PROPOSED`, fora
   do mais barato. Teste na Task 3 e 6.
4. **O mesmo link duas vezes** (com `utm_*`, `#`, `www.` ou via redireção do KuantoKusta) — não
   cria oferta duplicada. Teste na Task 3 e 6.
5. **Primeira sincronização com muitos eventos antigos** — nenhuma notificação; o cursor salta
   para o último. Teste na Task 10.

---

### Task 1: Prova do KuantoKusta e páginas de teste

Medição, não produto. Corre neste PC (mesma ligação de casa do Pi).

**Files:**
- Create: `server/build.gradle.kts` (Kotlin JVM 21, `application`, Playwright, OkHttp, jsoup),
  `settings.gradle.kts` (incluir `:server`), `gradle/libs.versions.toml` (playwright, jsoup)
- Create: `server/src/main/kotlin/pt/walintel/server/tools/Probe.kt` (`main`) e uma task Gradle
  `:server:probe` (`JavaExec`, `--args`)
- Create: `core/src/test/resources/lojas/<loja>-<produto>.html` (páginas de produto guardadas)
- Create: `server/src/test/resources/kuantokusta/search-*.html`, `product-*.html`

**Interfaces:**
- Produces: as páginas guardadas usadas pelas Tasks 2, 5 e 6; no ledger, a tabela de cobertura
  e a lista `DIRECT_STORES` (lojas sem cobertura) que a Task 7 implementa.

- [ ] **Step 1:** `Probe.kt` com dois modos: `fetch <url> <ficheiro>` (HTTP como na Global
  Constraint; se for desafio, Chromium headless com o mesmo User-Agent; grava o HTML final e
  imprime código, tamanho, modo e se é desafio) e `kk <consulta>` (Chromium: abre
  `https://www.kuantokusta.pt/search?q=<consulta>`, grava, abre o primeiro produto, grava, e
  imprime as lojas e preços que encontrar no DOM).
- [ ] **Step 2:** Correr `kk` para 5 produtos de categorias diferentes (um teclado, um
  portátil, uns ténis, um eletrodoméstico, um livro) — pela marca e modelo e também pelo EAN.
- [ ] **Step 3:** Para cada uma das 8 lojas (Globaldata, PCComponentes, PCDiga, Amazon.es,
  FNAC, Darty, Rádio Popular, Worten), `fetch` de 1–2 páginas de produto para
  `core/src/test/resources/lojas/`, anotando o modo necessário (HTTP/Chromium).
- [ ] **Step 4:** Escrever no ledger: KuantoKusta legível com Chromium (sim/não); por loja,
  coberta pelo KuantoKusta (em quantos dos 5 produtos), modo de leitura, se a página tem
  EAN/MPN; forma dos links de saída do KuantoKusta (redireção?) e o seletor/estrutura das
  ofertas. Regra: `DIRECT_STORES` = lojas cobertas em menos de 3 dos 5 produtos. Se o
  KuantoKusta não for legível, `DIRECT_STORES` = as 8 e a Task 6 usa só adaptadores. Se o
  próprio Chromium não ler a maioria das 8 lojas, **parar e perguntar ao utilizador** (é o caso
  do SerpApi no design).
- [ ] **Step 5:** Retirar das páginas guardadas qualquer cookie, token de sessão ou dado do
  pedido (só o HTML público). Commit `chore(server): prova do KuantoKusta e páginas de teste`.

### Task 2: Extrator de páginas de produto em `core`

**Files:**
- Modify: `core/build.gradle.kts` (jsoup, plugin `kotlin-serialization`,
  `kotlinx-serialization-json`)
- Create: `core/src/main/kotlin/pt/walintel/core/wishlist/Extract.kt`, `Prices.kt`, `Codes.kt`,
  `Stores.kt`
- Test: `core/src/test/kotlin/pt/walintel/core/wishlist/ExtractTest.kt`, `PricesTest.kt`,
  `CodesTest.kt`, `StoresTest.kt`

**Interfaces:**
- Produces:
  - `data class ProductInfo(val name: String?, val brand: String?, val imageUrl: String?, val priceCents: Long?, val previousPriceCents: Long?, val currency: String?, val available: Boolean?, val gtin: String?, val mpn: String?)`
  - `fun extractProduct(html: String, url: String): ProductInfo` — ordem JSON-LD (`Product`,
    `ProductGroup`, `@graph`, `offers` como `Offer`/`AggregateOffer` → `price`/`lowPrice`,
    `priceCurrency`, `availability`, `image`, `brand`, `gtin13`/`gtin`/`gtin12`/`gtin8`, `mpn`),
    microdata (`itemprop`), OpenGraph/meta (`og:title`, `og:image`, `product:price:amount`),
    depois `STORE_RULES` (seletores por domínio, só onde as páginas da Task 1 precisarem).
    Campos que uma fonte não tem vêm da seguinte. Imagens relativas resolvidas contra `url`.
  - `fun parseSchemaPrice(value: String): Long?` (`"109.99"`, `"109"`, `109.99` como texto)
  - `fun parsePriceText(text: String): Long?` (formato pt: `"1.299,99 €"`, `"109,99€"`,
    `"€ 109,99"`, `"109 €"`)
  - `fun normalizeGtin(raw: String?): String?` — só dígitos; comprimento 8/12/13/14 com dígito
    de controlo válido; devolve com zeros à esquerda até 14; senão `null`
  - `fun normalizeMpn(raw: String?): String?` — maiúsculas, sem espaços, `-`, `.`, `/`; `null`
    se ficar com menos de 3 caracteres
  - `fun storeNameFor(url: String): String` — tabela: `pcdiga.com`→«PCDiga»,
    `globaldata.pt`→«Globaldata», `pccomponentes.pt`→«PCComponentes», `amazon.es`→«Amazon.es»,
    `fnac.pt`→«FNAC», `darty.pt`→«Darty», `radiopopular.pt`→«Rádio Popular»,
    `worten.pt`→«Worten», `kuantokusta.pt`→«KuantoKusta»; outros: domínio sem `www.` nem TLD,
    com a primeira letra maiúscula
  - `fun canonicalOfferUrl(url: String): String` — `https`, sem `www.`, sem fragmento, sem
    parâmetros `utm_*`, `gclid`, `fbclid`, `ref`, `tag`, `srsltid`; host em minúsculas; sem `/`
    final
  - `fun isChallengePage(html: String): Boolean` (marcadores da Global Constraint)

- [ ] **Step 1: Testes.** Para cada página de `lojas/`, um teste com os valores reais lidos à
  mão da página guardada (nome, preço em cêntimos, moeda, disponibilidade, GTIN/MPN quando
  existem). Mais:
  - `parsePriceText("1.299,99 €") == 129999L`, `("109,99€") == 10999L`, `("109 €") == 10900L`,
    `("grátis") == null`, `("0,00 €") == 0L`;
  - `parseSchemaPrice("109.99") == 10999L`, `("1299") == 129900L`, `("abc") == null`;
  - `normalizeGtin("5099206111919")` = o próprio com `"0"` à frente se o controlo for válido
    (calcular no teste), `normalizeGtin("5099206111918") == null`,
    `normalizeGtin("12345") == null`, EAN-8 válido → 14 dígitos;
  - `normalizeMpn(" 920-011-xx ") == "920011XX"`, `normalizeMpn("a-") == null`;
  - `storeNameFor("https://www.pcdiga.com/p/x") == "PCDiga"`,
    `storeNameFor("https://loja-exemplo.pt/x") == "Loja-exemplo"`;
  - `canonicalOfferUrl("http://www.Loja.pt/p/1/?utm_source=a&id=2#top") ==
    "https://loja.pt/p/1?id=2"`;
  - JSON-LD com `AggregateOffer` aninhado (caso pccomponentes.pt da `plener`) → `lowPrice`;
  - `isChallengePage` verdadeiro para um HTML com «Just a moment».
- [ ] **Step 2:** Correr `:core:test` — falha (funções não existem).
- [ ] **Step 3:** Implementar, portando a lógica de
  `~/Desktop/plener/src/PriceTracker.Infrastructure/Scraping/` (`JsonLdProductParser.cs`,
  `MicrodataProductParser.cs`, `PriceTextParser.cs`, `HtmlPriceExtractor.cs`).
- [ ] **Step 4:** `:core:test` passa. Commit `feat(core): extrator de páginas de produto`.

### Task 3: Regras da wishlist e DTOs da API em `core`

**Files:**
- Create: `core/src/main/kotlin/pt/walintel/core/wishlist/Api.kt`, `Match.kt`, `Watch.kt`,
  `Health.kt`, `SavingTip.kt`, `Purchase.kt`
- Test: `MatchTest.kt`, `WatchTest.kt`, `HealthTest.kt`, `SavingTipTest.kt`, `PurchaseTest.kt`

**Interfaces:**
- Produces (todos `@Serializable` os DTOs; instantes em epoch millis `Long`):
  - `const val API_VERSION = 1`
  - `enum class ProductStatus { WANT, BOUGHT, GAVE_UP }`, `enum class OfferState { CONFIRMED, PROPOSED, REJECTED }`,
    `enum class OfferSource { ORIGIN, KUANTOKUSTA, ADAPTER, MANUAL }`, `enum class ReadMode { HTTP, BROWSER, MANUAL }`,
    `enum class DiscoveryState { RUNNING, DONE, FAILED }`,
    `enum class EventType { PRICE_DROP, BELOW_TARGET, BACK_IN_STOCK, STORE_FAILING, OFFER_PROPOSED }`
  - `InfoDto(version: String, apiVersion: Int)`
  - `ListDto(id: Long, name: String, icon: String, color: Int, position: Int)`
  - `ProductDto(id: Long, listId: Long, name: String, brand: String?, ean: String?, mpn: String?, imageUrl: String?, notes: String?, priority: Int, targetPriceCents: Long?, status: ProductStatus, statusChangedAt: Long, createdAt: Long, discovery: DiscoveryState)`
  - `OfferDto(id: Long, productId: Long, url: String, store: String, priceCents: Long?, previousPriceCents: Long?, shippingCents: Long?, currency: String, available: Boolean?, variant: String?, state: OfferState, source: OfferSource, mode: ReadMode, lastReadAt: Long?, lastSuccessAt: Long?, lastError: String?)`
  - `WishlistDto(lists: List<ListDto>, products: List<ProductDto>, offers: List<OfferDto>)`
  - `PricePointDto(day: String /* ISO */, lowestCents: Long)`, `HistoryDto(points: List<PricePointDto>, min90Cents: Long?)`
  - `EventDto(id: Long, at: Long, type: EventType, productId: Long?, offerId: Long?, store: String?, priceCents: Long?)`
  - `StoreHealthDto(store: String, reads7d: Int, ok7d: Int, failingSince: Long?)`
  - `SearchResultDto(title: String, imageUrl: String?, priceCents: Long?, url: String)`
  - pedidos: `NewListRequest(name, icon, color)`, `UpdateListRequest(name?, icon?, color?, position?)`,
    `AddProductRequest(listId: Long, url: String)`, `UpdateProductRequest(name?, listId?, notes?, priority?, targetPriceCents?, clearTarget: Boolean = false, status?)`,
    `AddOfferRequest(url: String)`, `ManualPriceRequest(priceCents: Long)`
  - `enum class Match { SAME, DIFFERENT, UNKNOWN }`; `fun matchProduct(reference: ProductInfo, candidate: ProductInfo): Match` —
    ambos com GTIN normalizado → igual SAME, diferente DIFFERENT; senão ambos com MPN
    normalizado e a mesma marca (`normalize` de `core.text`) → SAME, MPN diferente →
    DIFFERENT; senão UNKNOWN. O nome nunca decide.
  - `fun effectiveCents(offer: OfferDto): Long?` (preço + portes ou 0); `fun lowestOffer(offers: List<OfferDto>): OfferDto?` —
    só `CONFIRMED`, `available != false`, com preço; menor `effectiveCents`, empate → menor `id`.
  - `data class PriceWatch(val referenceCents: Long?, val anyAvailable: Boolean?, val belowTargetNotified: Boolean)`;
    `fun advanceWatch(watch: PriceWatch, lowestCents: Long?, anyAvailable: Boolean, targetCents: Long?): Pair<PriceWatch, List<EventType>>` —
    referência inicial = primeiro valor; `PRICE_DROP` quando `ref - lowest >= 100` ou
    `(ref - lowest) * 100 >= 3 * ref`, e então `ref = lowest`; uma subida põe `ref = lowest`;
    descidas abaixo do limiar não mexem na referência. `BELOW_TARGET` quando
    `lowest <= target` e ainda não avisado (marca); a marca limpa quando `lowest > target` ou
    sem alvo. `BACK_IN_STOCK` quando `watch.anyAvailable == false` e agora `true`.
  - `data class ReadOutcome(val store: String, val productId: Long, val at: Long, val ok: Boolean)`;
    `fun failingSince(reads: List<ReadOutcome>): Long?` — leituras de uma loja, mais recentes
    primeiro; junta as falhas seguidas até à primeira leitura boa; se envolverem ≥ 3 produtos
    diferentes, devolve o `at` da mais antiga dessas falhas; senão `null`.
  - `fun weeksToSave(priceCents: Long, avgSavedPerMonthCents: Long): Int?` — `null` se
    `avg <= 0`; senão `ceil(price / (avg / 4.345))`.
  - `fun visitsEquivalent(priceCents: Long, avgVisitCents: Long): Double?` — `null` se `avg <= 0`.
  - `fun findPurchase(debits: List<Movement>, store: String, priceCents: Long, boughtOn: LocalDate): Movement?` —
    débitos com data em `[boughtOn, boughtOn + 14 dias]`, comerciante que contém
    `normalize(store)` sem espaços ou o radical do domínio (ex. «pcdiga»), `|valor|` dentro de
    ±10% de `priceCents`; o mais próximo no valor, empate → o mais cedo.

- [ ] **Step 1: Testes** (valores exatos):
  - `matchProduct`: GTIN igual com nomes diferentes → SAME; GTIN diferente com nomes iguais →
    DIFFERENT; sem códigos e nomes iguais («Teclado Exemplo K1 PT» vs «… ES») → UNKNOWN; MPN
    igual e marca «Logi» vs «LOGI» → SAME; MPN igual e marca diferente → UNKNOWN.
  - `lowestOffer`: 10 000 + portes 500 vs 10 300 sem portes → a de 10 300; `PROPOSED` mais
    barata ignorada; `available = false` ignorada; empate → menor id; vazia → null.
  - `advanceWatch`: ref 10 000 → 9 950 (−50, 0,5%) sem evento e ref 10 000; → 9 700 (−3%) →
    PRICE_DROP, ref 9 700; ref 2 000 → 1 900 (−100) → PRICE_DROP; ref 9 700 → 9 900 → ref
    9 900 sem evento; alvo 9 000 e 8 990 → BELOW_TARGET uma vez, 8 950 a seguir sem
    BELOW_TARGET, 9 100 limpa, 8 990 de novo → BELOW_TARGET; `anyAvailable` false → true →
    BACK_IN_STOCK; `null` → true sem evento.
  - `failingSince`: 3 falhas em 3 produtos → `at` da mais antiga; 3 falhas em 2 produtos →
    null; falha, falha, ok, falha → null.
  - `weeksToSave(43450, 10000) == 19` (10 000/4,345 ≈ 2 301,5 → 43 450/2 301,5 = 18,9 → 19);
    `weeksToSave(1, 0) == null`.
  - `findPurchase`: débito de −98,00 € em «PCDIGA LISBOA» 3 dias depois, preço 99,99 € →
    encontra; −120,00 € → null; 15 dias depois → null; dois candidatos → o de valor mais
    próximo.
  - Ida e volta JSON de `WishlistDto` e `EventDto` com `Json { ignoreUnknownKeys = true }`.
- [ ] **Step 2:** `:core:test` falha.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `:core:test` passa. Commit `feat(core): regras e API da wishlist`.

### Task 4: Armazenamento do servidor

**Files:**
- Modify: `server/build.gradle.kts` (sqlite-jdbc, Ktor, kotlinx-serialization, testes)
- Create: `server/src/main/kotlin/pt/walintel/server/store/Database.kt`, `WishlistStore.kt`,
  `Backups.kt`, `Token.kt`
- Test: `server/src/test/kotlin/pt/walintel/server/store/WishlistStoreTest.kt`, `BackupsTest.kt`,
  `TokenTest.kt`

**Interfaces:**
- Consumes: DTOs da Task 3.
- Produces:
  - `class WishlistStore(file: Path, clock: Clock)` com: `snapshot(): WishlistDto`;
    `createList`, `updateList`, `deleteList(id)` (apaga produtos e ofertas em cascata);
    `createProduct(listId, name, sourceUrl): ProductDto`; `updateProduct(id, UpdateProductRequest): ProductDto`
    (mudar `status` atualiza `statusChangedAt`); `deleteProduct(id)`; `setDiscovery(id, DiscoveryState)`;
    `setProductInfo(id, ProductInfo)` (só preenche campos vazios, nunca apaga nome existente);
    `upsertOffer(productId, url, store, source, state): OfferDto?` (`null` se já existe o mesmo
    `canonicalOfferUrl` nesse produto, incluindo `REJECTED`); `setOfferState(id, OfferState)`;
    `recordRead(offerId, ProductInfo?, mode, error: String?)` (com preço: atualiza preço,
    `previousPriceCents`, disponível, `lastSuccessAt`, insere em `price` se mudou ou se passaram
    24 h; sem preço/erro: só `lastReadAt` e `lastError`; escreve sempre `read_log`);
    `setManualPrice(offerId, cents)`; `offersDue(now, every: Duration): List<OfferDto>`;
    `productsForRediscovery(now, every: Duration)`; `history(productId): HistoryDto`
    (mais barato confirmado por dia, últimos 365 dias; `min90Cents`); `readOutcomes(store, limit)`;
    `watch(productId): PriceWatch` / `saveWatch`; `addEvent(...)`: `EventDto`;
    `events(since: Long?, limit = 500): List<EventDto>`; `storeHealth(now): List<StoreHealthDto>`.
  - Esquema SQL das tabelas do design (`list`, `product`, `offer`, `price`, `read_log`,
    `event`) mais `watch(product_id, reference_cents, any_available, below_target_notified)`;
    chaves estrangeiras com `ON DELETE CASCADE`; `PRAGMA foreign_keys = ON`, `journal_mode = WAL`;
    versão do esquema em `PRAGMA user_version = 1`.
  - `class Backups(dataDir: Path, clock: Clock) { fun runDaily(db: WishlistStore) }` —
    `backups/walintel-AAAA-MM-DD.db`, guarda as 7 mais recentes.
  - `object Token { fun loadOrCreate(dataDir: Path): String; fun rotate(dataDir: Path): String }`
    — 32 bytes aleatórios (`SecureRandom`) em base64url sem `=`, ficheiro `token` com permissões
    só do dono quando o sistema o permitir.

- [ ] **Step 1: Testes** (SQLite em pasta temporária, `Clock` fixo): ida e volta de lista →
  produto → oferta; `upsertOffer` com `utm_source` no mesmo URL → `null`; URL de oferta
  `REJECTED` → `null`; `recordRead` com preço igual 2× no mesmo dia → 1 ponto em `price`;
  erro depois de sucesso mantém `priceCents` e `lastSuccessAt` e põe `lastError`;
  `deleteList` apaga produtos e ofertas; `offersDue` não devolve ofertas de produtos `BOUGHT`/
  `GAVE_UP` nem `MANUAL` nem `REJECTED`; `history` com duas ofertas confirmadas e uma proposta
  mais barata → usa só confirmadas; `events(since = 3)` devolve só id > 3; backups: 9 dias
  seguidos → ficam 7 ficheiros; `Token.loadOrCreate` 2× → o mesmo; `rotate` → diferente.
- [ ] **Step 2:** `:server:test` falha.
- [ ] **Step 3:** Implementar (JDBC direto, sem ORM).
- [ ] **Step 4:** `:server:test` passa. Commit `feat(server): armazenamento da wishlist`.

### Task 5: Leitura de páginas no servidor

**Files:**
- Create: `server/src/main/kotlin/pt/walintel/server/read/PageFetcher.kt`, `HttpFetcher.kt`,
  `BrowserFetcher.kt`, `ProductReader.kt`, `StorePacer.kt`
- Test: `server/src/test/kotlin/pt/walintel/server/read/ProductReaderTest.kt`, `StorePacerTest.kt`,
  `HttpFetcherTest.kt` (MockWebServer)

**Interfaces:**
- Consumes: `extractProduct`, `isChallengePage`, `storeNameFor` (Task 2).
- Produces:
  - `data class FetchedPage(val finalUrl: String, val status: Int, val html: String)`
  - `interface PageFetcher { suspend fun fetch(url: String): FetchedPage }`
  - `class HttpFetcher(client: OkHttpClient) : PageFetcher` (cabeçalhos e limite de 2 MB da
    Global Constraint; corta o corpo aos 2 MB)
  - `class BrowserFetcher(...) : PageFetcher, AutoCloseable` — um `Browser` Chromium headless
    partilhado, uma página de cada vez (`Mutex`), User-Agent igual, espera por JSON-LD
    `Product`/`og:price`/preço até 15 s e devolve o DOM
  - `sealed interface ReadResult { data class Ok(val info: ProductInfo, val finalUrl: String, val mode: ReadMode); data class Failed(val reason: String, val mode: ReadMode) }`
  - `class ProductReader(http: PageFetcher, browser: PageFetcher, pacer: StorePacer) { suspend fun read(url: String, forceBrowser: Boolean = false): ReadResult }`
    — HTTP; se status ≠ 2xx, `isChallengePage` ou `priceCents == null`, tenta o browser;
    falha se o browser também falhar. `reason`: «bloqueado (403)», «página de desafio»,
    «sem preço», «tempo esgotado», «erro de rede».
  - `class StorePacer(clock, random) { suspend fun <T> paced(store: String, block: suspend () -> T): T }`
    — por loja, um de cada vez e 2–5 s entre o fim de um e o início do seguinte.

- [ ] **Step 1: Testes** com `PageFetcher` falsos e as páginas da Task 1: HTTP com preço → Ok
  HTTP sem chamar o browser; HTTP 403 → browser → Ok BROWSER; HTTP 200 com «Just a moment» →
  browser; ambos desafio → Failed «página de desafio» (nunca Ok com preço 0); HTTP sem preço e
  browser sem preço → Failed «sem preço». `StorePacer` com relógio virtual
  (`kotlinx-coroutines-test`): dois pedidos à mesma loja ficam ≥ 2 s afastados, lojas diferentes
  não esperam. `HttpFetcher` com MockWebServer: envia `Accept-Language: pt-PT,pt;q=0.9`, segue
  301, corpo de 3 MB fica com 2 MB.
- [ ] **Step 2:** `:server:test` falha.
- [ ] **Step 3:** Implementar. `BrowserFetcher` não tem teste automático; acrescentar ao `Probe`
  um modo `read <url>` que usa `ProductReader` real e imprime o resultado.
- [ ] **Step 4:** `:server:test` passa; `:server:probe --args="read <url de uma loja bloqueada>"`
  devolve Ok BROWSER (anotar no relatório). Commit `feat(server): leitura de páginas`.

### Task 6: Descoberta no KuantoKusta e serviço da wishlist

**Files:**
- Create: `server/src/main/kotlin/pt/walintel/server/discover/OfferSource.kt`,
  `KuantoKustaSource.kt`, `server/src/main/kotlin/pt/walintel/server/WishlistService.kt`,
  `Scheduler.kt`
- Test: `KuantoKustaSourceTest.kt`, `WishlistServiceTest.kt`, `SchedulerTest.kt`

**Interfaces:**
- Consumes: Tasks 2–5.
- Produces:
  - `data class FoundOffer(val store: String, val url: String, val priceCents: Long?, val shippingCents: Long?)`
  - `interface OfferSource { val name: String; suspend fun search(query: String): List<SearchResultDto>; suspend fun offersFor(productUrl: String): List<FoundOffer> }`
    (para adaptadores diretos, `offersFor` recebe a consulta e devolve no máximo 1 oferta)
  - `class KuantoKustaSource(browser: PageFetcher, http: PageFetcher) : OfferSource` — pesquisa
    por EAN, depois MPN, depois nome (até 10 resultados); lê ofertas da página do produto (a
    estrutura registada na Task 1); segue cada link de saída até ao URL final da loja
    (`finalUrl`) e devolve esse URL
  - `class WishlistService(store: WishlistStore, reader: ProductReader, sources: List<OfferSource>, clock: Clock, scope: CoroutineScope)` com:
    `suspend fun addProduct(req: AddProductRequest): ProductDto` (cria já com nome provisório
    a partir do URL e `discovery = RUNNING`, devolve logo, e continua em segundo plano: lê a
    origem → `ORIGIN` `CONFIRMED`; se `url` for do KuantoKusta não há origem e usa-se a página
    dele; descobre; para cada `FoundOffer` lê a página e decide pelo `matchProduct`:
    SAME → `CONFIRMED`, DIFFERENT → não guarda, UNKNOWN → `PROPOSED` + evento
    `OFFER_PROPOSED`; no fim `DONE`, ou `FAILED` se a origem e a descoberta falharem);
    `suspend fun addOffer(productId, url)` (lê e decide como acima; se o produto não tem códigos,
    entra `CONFIRMED` porque foi o utilizador que a colou); `confirm(offerId)`, `reject(offerId)`;
    `suspend fun refreshProduct(id)`; `suspend fun refreshDue()` (ofertas com mais de 6 h);
    `suspend fun rediscoverDue()` (semanal: só cria `PROPOSED`/`CONFIRMED` novas, nunca repete
    `REJECTED`); depois de cada leitura recalcula `lowestOffer` + `advanceWatch` e grava eventos;
    depois de cada falha recalcula `failingSince` da loja e grava `STORE_FAILING` uma vez por
    período de falha; `search(q)`.
  - `class Scheduler(service, backups, clock)` — ciclo: a cada 10 min `refreshDue()`; a cada
    hora `rediscoverDue()`; uma vez por dia `Backups.runDaily`. Um só ciclo de cada vez.

- [ ] **Step 1: Testes** (store real em pasta temporária, `PageFetcher`/`OfferSource` falsos):
  - `KuantoKustaSource` com as páginas guardadas: o número de ofertas, lojas e preços
    esperados (lidos à mão das páginas); links de redireção → URL final da loja.
  - Adicionar por link de loja com GTIN; o KuantoKusta devolve 3 ofertas: uma com o mesmo GTIN
    (CONFIRMED), uma com GTIN diferente (não guardada), uma sem códigos (PROPOSED + evento).
  - Oferta do KuantoKusta com o mesmo URL da origem mais `?utm_source=kk` → não duplica.
  - Origem que falha e descoberta que falha → `FAILED`; o produto continua na lista.
  - Leitura nova com preço 3% abaixo → evento PRICE_DROP com `store` e `priceCents`.
  - 3 falhas seguidas da mesma loja em 3 produtos → um evento STORE_FAILING; quarta falha →
    nenhum novo; leitura boa e depois 3 falhas → novo evento.
  - `rediscoverDue` não recria uma oferta `REJECTED`.
  - Produto `BOUGHT` não é lido por `refreshDue`.
- [ ] **Step 2:** `:server:test` falha.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `:server:test` passa. Commit `feat(server): descoberta e atualização de preços`.

### Task 7: Adaptadores diretos (só para `DIRECT_STORES`)

Se a Task 1 registou `DIRECT_STORES` vazia, esta task fica feita com uma nota no ledger.

**Files:**
- Create: `server/src/main/kotlin/pt/walintel/server/discover/adapters/<Loja>Adapter.kt` (um por
  loja da lista)
- Test: `.../adapters/<Loja>AdapterTest.kt` com páginas de pesquisa guardadas em
  `server/src/test/resources/adapters/`

**Interfaces:**
- Consumes: `OfferSource`, `PageFetcher`, `extractProduct`.
- Produces: um `OfferSource` por loja, registado na lista de `sources` do `WishlistService`.
  Pesquisa EAN → MPN → nome; devolve o primeiro resultado como `FoundOffer` (a decisão
  SAME/UNKNOWN continua a ser do serviço). Onde a loja usar um serviço de pesquisa com chave
  pública na própria página (ex. Algolia na Darty/Worten), lê a chave da página em cada
  arranque em vez de a escrever no código.

- [ ] **Step 1:** Guardar (com `Probe fetch`) uma página/resposta de pesquisa por loja e
  escrever o teste: consulta conhecida → URL do produto esperado e preço.
- [ ] **Step 2:** Teste falha. **Step 3:** Implementar. **Step 4:** Passa. Commit
  `feat(server): adaptadores de pesquisa diretos`.

### Task 8: API HTTP, arranque, Docker e CI

**Files:**
- Create: `server/src/main/kotlin/pt/walintel/server/Main.kt`, `Api.kt`
- Create: `server/Dockerfile`, `server/deploy/docker-compose.yml`, `server/deploy/serve.json`,
  `server/deploy/.env.example`, `server/deploy/README.md`
- Create: `.github/workflows/server-image.yml`
- Modify: `.github/workflows/check.yml` (acrescentar `:server:test` e os relatórios do servidor)
- Test: `server/src/test/kotlin/pt/walintel/server/ApiTest.kt` (Ktor `testApplication`)

**Interfaces:**
- Consumes: `WishlistService`, `WishlistStore`, `Token`.
- Produces — rotas (todas JSON, `/api/v1`):
  - `GET /info` (sem token) → `InfoDto(version, API_VERSION)`
  - `GET /wishlist` → `WishlistDto`
  - `POST /lists` `NewListRequest` → `ListDto`; `PATCH /lists/{id}`; `DELETE /lists/{id}`
  - `POST /products` `AddProductRequest` → `ProductDto` (202 com a descoberta a correr);
    `PATCH /products/{id}` `UpdateProductRequest` → `ProductDto`; `DELETE /products/{id}`;
    `POST /products/{id}/refresh` → 202; `GET /products/{id}/history` → `HistoryDto`
  - `POST /products/{id}/offers` `AddOfferRequest` → `OfferDto`;
    `POST /offers/{id}/confirm`; `POST /offers/{id}/reject`;
    `PUT /offers/{id}/manual` `ManualPriceRequest` → `OfferDto` (passa a `MANUAL`)
  - `GET /events?since={id}` → `List<EventDto>`; `GET /health/stores` → `List<StoreHealthDto>`
  - `GET /search?q=` → `List<SearchResultDto>`
  - Erros: 400 com `{"error": "<texto>"}` (URL inválido, lista inexistente), 404, 401.
- `Main.kt`: `walintel-server` sem argumentos arranca (lê `WALINTEL_DATA`, `WALINTEL_PORT`,
  `WALINTEL_PUBLIC_URL`; cria o token; escreve no log
  `Ligação para o telemóvel: walintel://servidor?url=<WALINTEL_PUBLIC_URL codificado>&token=<token>`;
  arranca o `Scheduler`); `walintel-server new-token` roda o token e escreve a ligação nova.
  A versão vem do `version` do Gradle (igual à da app).
- Docker: build em dois andares (JDK 21 → `installDist`) para a imagem
  `mcr.microsoft.com/playwright/java:v<versão>-noble`, com
  `PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1` e os browsers da imagem; `ENTRYPOINT` o script do
  `installDist`. `docker-compose.yml`: serviços `tailscale` (`tailscale/tailscale:stable`,
  `container_name: walintel-tailscale`, `hostname: walintel`, `TS_AUTHKEY`, `TS_STATE_DIR`,
  `TS_SERVE_CONFIG=/config/serve.json`, volume `ts-state`) e `server`
  (`ghcr.io/pointerjs00/walintel-server:latest`, `container_name: walintel-server`,
  `network_mode: service:tailscale`, volume `data:/data`); ambos `restart: unless-stopped`.
  `serve.json`: HTTPS 443 de `${TS_CERT_DOMAIN}` para `http://127.0.0.1:8787`.
  `.env.example`: `TS_AUTHKEY=`, `WALINTEL_PUBLIC_URL=https://walintel.<a-tua-tailnet>.ts.net`.
  `deploy/README.md` (pt-PT): ativar MagicDNS e certificados HTTPS na consola da Tailscale,
  gerar a chave de autenticação, `docker compose up -d`, `docker logs walintel-server` para a
  ligação, atualizar com `docker compose pull && docker compose up -d`, `new-token`.
- `server-image.yml`: em tags `v*`, QEMU + buildx `linux/arm64`, publica
  `ghcr.io/pointerjs00/walintel-server:<versão sem v>` e `:latest`; `permissions: packages: write`.

- [ ] **Step 1: Testes** (`testApplication` com store temporária e fontes falsas): `/info`
  sem token → 200 com `apiVersion == 1`; `/wishlist` sem token → 401, com token errado → 401;
  criar lista → adicionar produto → aparece em `/wishlist` com `discovery == RUNNING` e depois
  `DONE`; `POST /products` com `url = "isto não é um link"` → 400; `/events?since=` devolve só
  os novos; `PATCH` com `clearTarget = true` limpa o alvo; `DELETE /lists/{id}` inexistente → 404.
- [ ] **Step 2:** Falha. **Step 3:** Implementar.
- [ ] **Step 4:** `:server:test` passa; `docker build -f server/Dockerfile .` conclui neste PC
  se houver Docker (senão anotar no ledger que só o CI o constrói); o servidor arranca
  localmente com `:server:run` e `curl http://127.0.0.1:8787/api/v1/info` responde.
  Commit `feat(server): API, Docker e CI`.

### Task 9: Dados da wishlist na app

**Files:**
- Modify: `app/build.gradle.kts`, `gradle/libs.versions.toml` (Coil 3 compose + okhttp),
  `data/db/Entities.kt`, `data/db/Daos.kt`, `data/db/WalIntelDatabase.kt` (versão 4),
  `data/SettingsRepository.kt`, `di/DataModule.kt`
- Create: `app/src/main/kotlin/pt/walintel/wishlist/WishlistApi.kt`, `WishlistRepository.kt`,
  `ServerLink.kt`
- Test: `app/src/test/.../wishlist/WishlistApiTest.kt` (MockWebServer),
  `WishlistRepositoryTest.kt`, `ServerLinkTest.kt`, `MigrationTest` (3 → 4)

**Interfaces:**
- Consumes: DTOs da Task 3.
- Produces:
  - Entidades: `WishListEntity` (`wish_lists`), `WishProductEntity` (`wish_products`),
    `WishOfferEntity` (`wish_offers`) com os campos dos DTOs; `PurchaseLinkEntity`
    (`wish_purchase_links`: `productId` PK, `transactionId` FK `transactions` `ON DELETE CASCADE`).
    `WishlistDao` com `replaceAll(lists, products, offers)` numa transação (sem tocar em
    `wish_purchase_links` de produtos que continuam) e `Flow`s por lista e por produto.
  - `SettingsRepository`: `wishlistServer: Flow<ServerConfig?>` (`data class ServerConfig(val url: String, val token: String)`),
    `setWishlistServer(ServerConfig?)`, `wishlistEventCursor: Flow<Long?>` / `setWishlistEventCursor`,
    `wishlistSyncedAt: Flow<Long?>` / `setWishlistSyncedAt`.
  - `class WishlistApi(client: OkHttpClient, json: Json)` com um método por rota da Task 8,
    recebendo `ServerConfig`; erros como `sealed class ApiError : Exception { Unreachable, Unauthorized, Incompatible(serverVersion), Http(code, message) }`.
  - `class WishlistRepository` com `state: Flow<WishlistState>`
    (`data class WishlistState(val configured: Boolean, val lists, val products, val offers, val syncedAt: Long?, val problem: ApiError?)`),
    `suspend fun sync(): Result<Unit>` (`GET /wishlist` → `replaceAll`, `syncedAt`), e uma função
    por escrita (`addProduct`, `addOffer`, `confirm`, `reject`, `update`, `delete`, listas,
    `manualPrice`, `refresh`, `history`, `search`) que chama a API e depois `sync()`.
    `testConnection(config): Result<InfoDto>` (`/info` → versão; depois `/wishlist` para o token).
  - `fun parseServerLink(uri: String): ServerConfig?` — `walintel://servidor?url=…&token=…`;
    só aceita `url` `https://`; `null` senão.

- [ ] **Step 1: Testes:** MockWebServer — Bearer enviado; 401 → `Unauthorized`; ligação
  recusada → `Unreachable`; `apiVersion = 2` → `Incompatible`. Repositório (Room em memória,
  Robolectric): `sync` substitui tudo; falha de rede mantém a cópia e põe `problem =
  Unreachable` (Review Focus 1); sem servidor → `configured = false`. `parseServerLink` com
  `http://` → null; com ambos os parâmetros → config. `MigrationTest` 3 → 4 preserva os dados.
- [ ] **Step 2:** Falha. **Step 3:** Implementar; exportar `schemas/…/4.json`.
- [ ] **Step 4:** Gate passa. Commit `feat(wishlist): dados e cliente do servidor na app`.

### Task 10: Sincronização e avisos

**Files:**
- Create: `app/src/main/kotlin/pt/walintel/wishlist/WishlistSyncWorker.kt`, `WishlistScheduler.kt`,
  `WishlistNotifier.kt`
- Modify: `WalIntelApplication.kt` (agendar ao arrancar), `MainActivity.kt` (sincronizar ao abrir)
- Test: `WishlistSyncWorkerTest.kt`, `WishlistNotifierTest.kt`

**Interfaces:**
- Consumes: `WishlistRepository`, `WishlistApi.events`, `SettingsRepository`.
- Produces: trabalho periódico único `wishlist-sync` de 1 h, com rede; `doWork` = `sync()`,
  depois `events(since = cursor)`; se o cursor for `null`, grava o maior id e **não notifica**;
  senão uma notificação por evento (canal «Wishlist», textos da Global Constraint, nome do
  produto da cópia local, preços com `formatEuros`, datas com `formatShortDay`), toque abre o
  produto (`WishlistProductRoute`) ou, para STORE_FAILING, as Definições do servidor; grava o
  cursor. Sem servidor configurado → `success` sem fazer nada. Depois da sincronização corre a
  ligação de compras (Task 12, `PurchaseLinker.run()`).

- [ ] **Step 1: Testes** (WorkManager de teste, API falsa): cursor `null` com 50 eventos → 0
  notificações e cursor = maior id (Review Focus 5); cursor 10 e eventos 11–12 → 2
  notificações com os textos exatos; servidor inacessível → `retry` sem mexer no cursor.
- [ ] **Step 2:** Falha. **Step 3:** Implementar (seguir `RecapScheduler`/`RecapNotifier`).
- [ ] **Step 4:** Gate passa. Commit `feat(wishlist): sincronização e avisos`.

### Task 11: Separador Wishlist, listas e adicionar

**Files:**
- Modify: `ui/navigation/Routes.kt`, `ui/navigation/WalIntelRoot.kt`, `AndroidManifest.xml`,
  `MainActivity.kt`, `res/values/strings.xml`
- Create: `app/src/main/kotlin/pt/walintel/ui/wishlist/WishlistScreen.kt`, `ListScreen.kt`,
  `AddSheet.kt`, `WishlistViewModel.kt`, `platform/IncomingLinks.kt`
- Test: `WishlistScreenTest.kt`, `AddSheetTest.kt`, `IncomingLinksTest.kt`, capturas Roborazzi,
  `NavigationTest` (4 separadores)

**Interfaces:**
- Consumes: `WishlistRepository`, `parseServerLink`.
- Produces: rotas `@Serializable data object WishlistRoute`, `data class WishlistListRoute(val listId: Long)`,
  `data class WishlistProductRoute(val productId: Long)`, `data object WishlistServerRoute`;
  as três primeiras contam como separador 3. `class IncomingLinks` (igual a `IncomingFiles`:
  `offer`, `take`) para links partilhados e de emparelhamento, só consumidos depois de
  desbloquear. Manifesto: `SEND` `text/plain` e `VIEW` `walintel://servidor`.

- [ ] **Step 1: Testes:**
  - Barra com 4 separadores e «Wishlist» selecionável; produto aberto mantém «Wishlist»
    selecionado.
  - Sem servidor → «Configura o servidor da wishlist», o texto de ajuda e um botão para as
    Definições do servidor.
  - Com dados → cartões das listas com «2 produtos · 189,98 €» (soma do `lowestOffer` dos
    produtos `WANT`; produtos sem oferta não somam).
  - «Nova lista» (nome, ícone, cor) chama `createList`; renomear/apagar a partir do menu da
    lista (apagar pede confirmação com o número de produtos).
  - Lista → grelha com nome, preço mais baixo e loja; seta ↓ quando
    `previousPriceCents > priceCents` da oferta mais barata e lida nos últimos 7 dias.
  - `AddSheet`: área de transferência com URL sugere-o; «Pesquisar por nome» mostra resultados
    de `search` e escolher um chama `addProduct` com esse URL; sem ligação → «Sem ligação ao
    servidor» e «Tentar outra vez».
  - `SEND` com texto «Vê isto https://loja-exemplo.pt/p/1 !» → abre `AddSheet` com
    `https://loja-exemplo.pt/p/1`; texto sem URL → ignorado.
  - `VIEW walintel://servidor?...` → abre as Definições do servidor preenchidas (sem gravar até
    «Testar ligação» passar).
  - Capturas: Wishlist com listas, lista em grelha, estado sem servidor (tema escuro e claro).
- [ ] **Step 2:** Falha. **Step 3:** Implementar; ícones das listas a partir do `IconCatalog`.
- [ ] **Step 4:** Gate passa; gravar capturas. Commit `feat(ui): separador Wishlist`.

### Task 12: Ecrã do produto, compra e dica F

**Files:**
- Create: `ui/wishlist/ProductScreen.kt`, `ProductViewModel.kt`, `OfferRow.kt`,
  `app/src/main/kotlin/pt/walintel/wishlist/PurchaseLinker.kt`
- Modify: `importing/StatementImporter.kt` (chamar `PurchaseLinker.run()` no fim de cada
  importação), `strings.xml`
- Test: `ProductScreenTest.kt`, `PurchaseLinkerTest.kt`, `ProductViewModelTest.kt`, capturas

**Interfaces:**
- Consumes: `lowestOffer`, `effectiveCents`, `weeksToSave`, `visitsEquivalent`, `findPurchase`
  (Task 3), `WishlistRepository`, `PaceChart` ou `BalanceChart` para o histórico, os dados de
  Sobrou e de categorias que o `AnalysisRepository` já calcula.
- Produces: `class PurchaseLinker { suspend fun run() }` — para cada produto `BOUGHT` há ≤ 14
  dias sem ligação, `findPurchase` com o preço da oferta mais barata confirmada da altura (ou
  do produto) e a loja dessa oferta; grava `PurchaseLinkEntity`.

- [ ] **Step 1: Testes:**
  - Tabela ordenada por `effectiveCents`; a mais barata em destaque; «portes ?» quando
    `shippingCents == null`, «+ 4,99 € portes» quando há; «Esgotado» para `available ==
    false` (vai para depois das disponíveis); «há 3 h» a partir de `lastSuccessAt`; oferta com
    `lastError` e `lastSuccessAt` antigo mostra «Não consegui ler desde 3 dez» e fica no fim.
  - Secção «Confirma se é o mesmo» só com `PROPOSED`; «É o mesmo»/«Não é» chamam
    `confirm`/`reject`.
  - `discovery == RUNNING` → «A procurar noutras lojas…».
  - «Adicionar outra loja» (colar link → `addOffer`), «Atualizar agora» (`refresh`),
    «Desisti» (`update(status = GAVE_UP)`), preço-alvo e notas editáveis; tocar no preço de uma
    oferta permite escrever o preço à mão (`manualPrice`, aceita `109,99` via
    `parseEuroInput`); sem ligação, estes botões ficam desativados com «Sem ligação ao
    servidor».
  - Histórico: com ligação, gráfico e «Mínimo dos 90 dias: 89,99 €»; sem ligação, «O histórico
    precisa de ligação ao servidor».
  - Dica F com Sobrou médio dos 3 meses antes do mês do último movimento = 100,00 € e preço
    434,50 € → «Ao teu ritmo de poupança, juntas isto em 19 semanas»; Sobrou ≤ 0 → sem a dica.
    Segunda linha com a categoria de despesa com mais movimentos nesses 3 meses e o gasto médio
    por movimento.
  - «Marcar como comprado» → `update(status = BOUGHT)` e `PurchaseLinker.run()`; com ligação
    gravada, «Comprado: 98,00 € a 4 dez» e toque abre o movimento.
  - `PurchaseLinker`: produto comprado há 20 dias não é procurado; ligação já existente não
    muda; importação nova com o débito certo liga-o.
  - Capturas: produto com 4 ofertas (uma proposta, uma com erro), escuro e claro.
- [ ] **Step 2:** Falha. **Step 3:** Implementar (imagem com Coil e transição partilhada como
  nas outras rotas).
- [ ] **Step 4:** Gate passa; gravar capturas. Commit `feat(ui): ecrã do produto`.

### Task 13: Definições do servidor

**Files:**
- Create: `ui/settings/WishlistServerScreen.kt`, `WishlistServerViewModel.kt`
- Modify: `ui/settings/SettingsScreen.kt` (entrada «Servidor da wishlist»), `WalIntelRoot.kt`
- Test: `WishlistServerScreenTest.kt`, capturas

**Interfaces:**
- Consumes: `WishlistRepository.testConnection`, `SettingsRepository.setWishlistServer`,
  `WishlistApi.health`, `IncomingLinks`.
- Produces: o ecrã `WishlistServerRoute`: campos «Endereço» e «Código», «Testar ligação»
  (grava só se passar: «Ligado · servidor 0.6.0»; erros «Sem ligação ao servidor», «Código
  errado», «Versão do servidor incompatível — atualiza o servidor»/«… a app»), lista por loja
  «PCDiga · 41 de 42 leituras» e, se `failingSince`, «A falhar desde 3 dez» em cor de erro;
  «Desligar» apaga a configuração e a cópia local.

- [ ] **Step 1: Testes:** ligação de emparelhamento preenche os campos; teste com 401 mostra
  «Código errado» e não grava; teste bem-sucedido grava e corre `sync`; «Desligar» limpa;
  saúde das lojas mostra a contagem e o estado de falha. Captura do ecrã ligado.
- [ ] **Step 2:** Falha. **Step 3:** Implementar. **Step 4:** Gate passa. Commit
  `feat(ui): definições do servidor da wishlist`.

### Task 14: Versão, README e revisão final

**Files:**
- Modify: `app/build.gradle.kts` (`versionCode = 8`, `versionName = "0.6.0"`),
  `server/build.gradle.kts` (`version = "0.6.0"`), `README.md`
- Modify: este plano (secção «Estado»)

- [ ] **Step 1:** Versões. README: o princípio «Os dados não saem do telemóvel» passa a dizer
  que os dados financeiros nunca saem do telemóvel e que a wishlist usa um servidor opcional do
  próprio utilizador (Pi + Tailscale), com ligação para `server/deploy/README.md`; acrescentar a
  Wishlist a «O que faz hoje (0.6.0)».
- [ ] **Step 2:** Gate completo passa; `:app:packageRelease` gera `dist/WalIntel-0.6.0.apk`
  assinado com o certificado esperado.
- [ ] **Step 3:** Commit `chore: 0.6.0` e atualizar «Estado».

## Fora deste plano

- Categoria do produto (o design original usava-a para a dica F e para ligar a compra; aqui a
  dica F usa a categoria mais frequente e a compra liga pela loja). *Decisão do plano: sem uso
  real, fica de fora.*
- Período de reflexão e alerta de promoções falsas (ideia 11), objetivos de poupança (ideia 4).

## Estado

- 2026-12-05: design aprovado (`057a2a4`); plano escrito. Próximo passo: Task 1.
- 2026-12-05: as 14 tarefas estão feitas (`36e9708`..`48a5760` mais o commit `chore: 0.6.0`);
  gate completo verde e `dist/WalIntel-0.6.0.apk` assinado com o certificado esperado. Próximo
  passo: revisão final do branch e publicação quando o utilizador autorizar.
- 2026-12-05: revisão final feita e ronda de correções aplicada (`d124494`..`0bf611e`): Rádio
  Popular com browser, lojas sem leitura aceites, pedido de notificações, atualização automática,
  pedidos lentos, avisos sem falsos alarmes, compras de −7 a +14 dias, links de partilha.
  Fica uma correção pequena por fazer: a mensagem «Ligação inválida» desaparece logo (o snackbar é
  cancelado em `WalIntelRoot.kt`). O APK em `dist/` é anterior às correções e tem de ser
  reconstruído antes de publicar. Próximo passo: essa correção, reconstruir, e publicar quando o
  utilizador autorizar (app 0.6.0 + imagem do servidor por tag `v0.6.0`).
- 2026-12-05: «Ligação inválida» corrigida (`e98b10a`). Publicada a 0.6.0: `main` = `829602d`,
  release `v0.6.0` com o APK (certificado verificado), imagem
  `ghcr.io/pointerjs00/walintel-server:0.6.0` construída pelo CI; CI verde. Próximo passo do
  utilizador: tornar a imagem pública e instalar no Pi (`server/deploy/README.md`). Depois:
  Investimentos.
