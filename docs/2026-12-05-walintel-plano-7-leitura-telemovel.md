# Ler preços no telemóvel — plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Nas lojas que bloqueiam o servidor, o preço é lido no telemóvel, à vista do utilizador,
com um toque (por oferta, por aviso no separador, por widget, por notificação ou por «Partilhar»),
e enviado ao servidor como uma leitura normal (0.7.0).

**Architecture:**
- `:core` ganha `ReadMode.PHONE`, a validade de 3 dias, as regras `needsPhone`/`phoneReadDue` e o
  pedido `PhoneReadRequest`; `API_VERSION = 2`.
- `:server` ganha `POST /api/v1/offers/{id}/phone-read` e deixa de ler sozinho ofertas `PHONE`.
- `:app` ganha um leitor puro de páginas (`PhonePageReader`), uma sessão testável
  (`PhoneReadSession`), o ecrã «Atualizar preços» com `WebView`, e os pontos de entrada: botão na
  oferta, aviso no separador, «Partilhar», widget e notificação diária.

**Tech Stack:** o de hoje (Kotlin 2.4, Ktor, SQLite, Compose + Material3 1.5.0, Room, WorkManager,
Hilt, Robolectric/Roborazzi). `android.webkit.WebView` e `AppWidgetProvider` são da plataforma:
**nenhuma biblioteca nova**.

**Spec:** `docs/2026-12-05-walintel-leitura-telemovel-design.md` (e, onde não contrariar,
`docs/2026-12-05-walintel-wishlist-design.md`).

## Global Constraints

- **Sem leitura escondida nem disfarce.** O `WebView` está sempre visível e só carrega depois de um
  toque do utilizador. Não se muda o User-Agent nem outras definições para parecer outro browser,
  não se esconde automação, não há proxies, nem leituras em segundo plano. JavaScript e DOM storage
  ligados (as páginas precisam), cookies persistentes (`CookieManager` por omissão).
- **Dados financeiros nunca chegam ao servidor** (como antes).
- **Dinheiro em cêntimos (`Long`).**
- **API:** `API_VERSION = 2`; pedido novo `POST /api/v1/offers/{id}/phone-read` com token.
- **Validade:** `PHONE_FRESH_MS = 3 dias` para ofertas `PHONE`; `FRESH_MS` (24 h) continua para as
  outras; `MANUAL` continua sempre fresca.
- **Tempos do ecrã:** leitura da página ao terminar de carregar e de **1500 ms** em 1500 ms; desiste
  ao fim de **20 s** sem preço; com página de desafio o relógio dos 20 s para, até **2 min** no total.
- **Testes sem rede nem browser.** HTML inventado ou já guardado em `core/src/test/resources/lojas/`.
  Dados de teste inventados («Teclado Exemplo K1», «Loja Exemplo»); nunca o nome «João».
- **Nunca abrir, ler, listar ou imprimir** `descarga.xls`, qualquer `*.xls` real ou `amostras_reais/`.
- **Gate:** `JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew -q :core:test
  :server:test :app:testDebugUnitTest :app:lintDebug` sem falhas e sem `Error:` em
  `app/build/reports/lint-results-debug.txt`.
- **App:** versão `0.7.0`, `versionCode = 9` (em `gradle.properties`). Room continua na `version = 4`
  (`ReadMode` guarda-se pelo nome; `PHONE` é só um valor novo).
- **Commits:** autor «João Sousa» `<278809396+pointerjs00@users.noreply.github.com>`, trailer
  `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Nunca `git push`.
- **Textos (pt-PT, por tu, em `strings.xml`), fixos:**
  - oferta: «Atualizar»;
  - ecrã: título «Atualizar preços»; «%1$d de %2$d · %3$s»; «Saltar»;
    «Resolve a verificação da loja para continuar»; «Não consegui ler o preço»; «Escrever preço»;
    «Esta página é de outro produto» (vem do servidor); «Sem ligação ao servidor»;
    «Tentar outra vez»; «Fechar»; resumo com plurais «1 atualizado» / «%d atualizados» e
    «1 falhou» / «%d falharam», juntos por « · », omitindo a parte que for 0; sem nada:
    «Nada para atualizar»;
  - aviso, widget e notificação: plurais «1 preço por confirmar» / «%d preços por confirmar»;
    botão «Atualizar»; widget com 0: «Preços em dia»; texto da notificação «Toca para os atualizar»;
  - definição: «Lembrar preços por confirmar».

## Review Focus

1. **A oferta ou o produto desapareceu entretanto** (apagado, comprado noutro lado): o servidor
   responde 404 → a sessão marca-a como falhada e segue, sem fechar o ecrã. Teste na Task 4.
2. **A página redirecionou para outro produto/variante:** 422 → «Esta página é de outro produto»,
   nada gravado no servidor. Testes nas Tasks 2 e 4.
3. **Sem ligação ao servidor a meio** (Tailscale desligado): a leitura feita não se perde;
   «Tentar outra vez» reenvia a mesma leitura, «Saltar» segue. Teste na Task 4.
4. **Rodar o ecrã ou sair e voltar** a meio: a sessão vive no ViewModel e retoma a mesma oferta.
   Teste na Task 5.
5. **Produto esgotado com preço:** conta como lido (`available = false`), não como «sem preço»;
   página sem preço ou com preço 0 → «sem preço». Testes nas Tasks 4 e 2.

---

### Task 1: Regras e pedido em `:core`

**Files:**
- Modify: `core/src/main/kotlin/pt/walintel/core/wishlist/Api.kt` (`ReadMode`, `API_VERSION`, `PhoneReadRequest`)
- Modify: `core/src/main/kotlin/pt/walintel/core/wishlist/Match.kt` (`isFresh`)
- Create: `core/src/main/kotlin/pt/walintel/core/wishlist/PhoneRead.kt`
- Test: `core/src/test/kotlin/pt/walintel/core/wishlist/PhoneReadTest.kt`, `MatchTest.kt`, `ApiTest.kt`

**Interfaces:**
- Produces:
  - `enum class ReadMode { HTTP, BROWSER, MANUAL, PHONE }`; `const val API_VERSION = 2`.
  - `@Serializable data class PhoneReadRequest(val finalUrl: String, val priceCents: Long, val currency: String? = null, val available: Boolean? = null, val name: String? = null, val brand: String? = null, val gtin: String? = null, val mpn: String? = null)`
  - `fun PhoneReadRequest.toProductInfo(): ProductInfo` (imageUrl e previousPriceCents a null).
  - `fun ProductInfo.toPhoneReadRequest(finalUrl: String): PhoneReadRequest?` (null se `priceCents` for null ou ≤ 0).
  - `const val PHONE_FRESH_MS: Long = 3L * 24 * 60 * 60 * 1000`
  - `fun needsPhone(offer: OfferDto): Boolean`
  - `fun phoneReadDue(offer: OfferDto, product: ProductDto, now: Long): Boolean`

- [ ] **Step 1: Testes que falham** (`PhoneReadTest`):
  - `needsPhone`: `CONFIRMED`+`PHONE` → true; `CONFIRMED`+`HTTP`+`lastError="bloqueado (403)"` → true;
    `CONFIRMED`+`MANUAL` → true; `CONFIRMED`+`HTTP` sem erro → false; `PROPOSED`/`REJECTED` → false.
  - `phoneReadDue` (produto `WANT`, `now = 10 dias`): `PHONE` com `lastSuccessAt = now − 3 d − 1 ms` → true,
    `= now − 3 d` → false; `HTTP` a falhar com `lastSuccessAt = null` → true, com `now − 24 h` → false,
    com `now − 24 h − 1` → true; `MANUAL` → false; produto `BOUGHT` → false.
  - `toPhoneReadRequest`: preço 0 → null; preço `3499`, `available=false` → pedido com `available=false`;
    `toProductInfo()` devolve os mesmos campos.
  - `MatchTest`: `isFresh` de uma oferta `PHONE` com `lastError = null` e `lastSuccessAt = now − 3 d − 1` → false;
    `now − 2 d` → true. `lowestOffer` ignora a `PHONE` caducada.
  - `ApiTest`: `PhoneReadRequest` faz ida e volta em JSON; `ReadMode.PHONE` serializa como `"PHONE"`.
- [ ] **Step 2:** `./gradlew :core:test` → falha a compilar.
- [ ] **Step 3: Implementar.** `isFresh`: `MANUAL` → true; `PHONE` → `lastSuccessAt != null && now − lastSuccessAt ≤ PHONE_FRESH_MS`
  (com ou sem `lastError`); resto como hoje. `phoneReadDue` como no spec (secção «Regras»).
- [ ] **Step 4:** `./gradlew :core:test` → passa.
- [ ] **Step 5: Commit** `feat(core): leitura no telemóvel — regras e pedido`.

### Task 2: Pedido `phone-read` no servidor

**Files:**
- Modify: `server/src/main/kotlin/pt/walintel/server/Api.kt` (rota nova junto às de ofertas)
- Modify: `server/src/main/kotlin/pt/walintel/server/WishlistService.kt` (`recordPhoneRead`, `refreshProduct`)
- Modify: `server/src/main/kotlin/pt/walintel/server/store/WishlistStore.kt` (`offersDue` exclui `PHONE`)
- Test: `server/src/test/kotlin/pt/walintel/server/WishlistServiceTest.kt`, `ApiTest.kt`, `store/…` (o teste existente de `offersDue`)

**Interfaces:**
- Consumes: Task 1 (`PhoneReadRequest`, `toProductInfo`, `ReadMode.PHONE`).
- Produces: `POST /api/v1/offers/{id}/phone-read` → 200 `OfferDto` | 404 (oferta inexistente) |
  422 `ErrorDto("Esta página é de outro produto")` | 400 (preço ≤ 0).
  `sealed interface PhoneReadResult { data class Recorded(val offer: OfferDto); data object DifferentProduct }`
  e `suspend fun WishlistService.recordPhoneRead(offerId: Long, req: PhoneReadRequest): PhoneReadResult`.

- [ ] **Step 1: Testes que falham:**
  - serviço: oferta HTTP a falhar recebe leitura `3499` → `Recorded`, oferta com `mode = PHONE`,
    `priceCents = 3499`, `lastError = null`, ponto novo no histórico; com preço anterior `3999` fica
    evento `PRICE_DROP` (regra de avisos de hoje).
  - serviço: produto com EAN `5601234567890` e pedido com `gtin = "4006381333931"` → `DifferentProduct`,
    oferta inalterada. Pedido sem códigos → `Recorded`.
  - serviço: `refreshProduct` e `refreshDue` não leem a oferta `PHONE` (o `PageFetcher` falso não é chamado).
  - store: `offersDue` não devolve ofertas `PHONE`.
  - API: 200 com corpo `OfferDto`; 404 para id inexistente; 422 com a mensagem; 400 para `priceCents = 0`;
    401 sem token.
- [ ] **Step 2:** `./gradlew :server:test` → falha.
- [ ] **Step 3: Implementar.** `recordPhoneRead`: preço ≤ 0 → `IllegalArgumentException` (vira 400 como
  as outras); `matchProduct(productRef(product), req.toProductInfo()) == Match.DIFFERENT` →
  `DifferentProduct`; senão, dentro de `synchronized(store)`: `store.recordRead(offerId, info, ReadMode.PHONE, null)`
  e `recomputeLocked(productId)`. Não mexe no `state` nem no URL da oferta.
  `refreshProduct` exclui também `mode == PHONE`.
- [ ] **Step 4:** `./gradlew :server:test` → passa.
- [ ] **Step 5: Commit** `feat(server): receber leituras feitas no telemóvel`.

### Task 3: Dados da app

**Files:**
- Modify: `app/src/main/kotlin/pt/walintel/wishlist/WishlistApi.kt` (`phoneRead`)
- Modify: `app/src/main/kotlin/pt/walintel/wishlist/WishlistRepository.kt` (`phoneRead`, `observePhoneDue`, `offerIdForUrl`)
- Modify: `app/src/main/kotlin/pt/walintel/data/db/` (DAO: consulta das ofertas e produtos, se faltar)
- Modify: `app/src/main/kotlin/pt/walintel/data/SettingsRepository.kt` (`wishlistPhoneReminder`, `wishlistPhoneRemindedAt`)
- Test: `app/src/test/kotlin/pt/walintel/wishlist/WishlistApiTest.kt`, `WishlistRepositoryTest.kt`

**Interfaces:**
- Consumes: Task 1; Task 2 (o pedido HTTP).
- Produces:
  - `suspend fun WishlistApi.phoneRead(config: ServerConfig, offerId: Long, request: PhoneReadRequest): OfferDto`
    (422 → `ApiError.Http(422, "Esta página é de outro produto")`, como os outros erros com corpo).
  - `suspend fun WishlistRepository.phoneRead(offerId: Long, request: PhoneReadRequest): Result<OfferDto>`
    (escreve a oferta devolvida na cópia Room e faz `polling.kick()`; usa o `write { }` de hoje).
  - `data class PhoneDueOffer(val offerId: Long, val productId: Long, val productName: String, val store: String, val url: String)`
  - `fun WishlistRepository.observePhoneDue(now: () -> Long = System::currentTimeMillis): Flow<List<PhoneDueOffer>>`
    — ofertas `phoneReadDue`, ordenadas por loja e depois por nome do produto.
  - `suspend fun WishlistRepository.phoneTargets(offerIds: List<Long>): List<PhoneDueOffer>` — as ofertas
    pedidas que existem e não estão rejeitadas (lista vazia → todas as `phoneReadDue` de agora).
  - `suspend fun WishlistRepository.offerIdForUrl(url: String): Long?` — oferta não rejeitada com o
    mesmo `canonicalOfferUrl`, ou null.
  - `SettingsRepository.wishlistPhoneReminder: Flow<Boolean>` (por omissão true) e
    `suspend fun setWishlistPhoneReminder(on: Boolean)`; `wishlistPhoneRemindedAt: Flow<Long?>` e
    `suspend fun setWishlistPhoneRemindedAt(at: Long)`.
- [ ] **Step 1: Testes que falham:** API (MockWebServer como os testes existentes): corpo JSON enviado,
  200 devolve `OfferDto`, 422 → `ApiError.Http` com a mensagem. Repositório: `phoneRead` atualiza a cópia
  Room; `observePhoneDue` com uma `PHONE` caducada, uma `PHONE` fresca, uma `HTTP` a falhar e uma
  rejeitada → só as duas devidas, na ordem certa; `offerIdForUrl` encontra
  `https://www.lojaexemplo.pt/teclado-k1?utm_source=x` para a oferta `https://www.lojaexemplo.pt/teclado-k1`;
  `phoneTargets(emptyList())` = as devidas.
- [ ] **Step 2:** `./gradlew :app:testDebugUnitTest --tests 'pt.walintel.wishlist.*'` → falha.
- [ ] **Step 3: Implementar** (conversões com `WishOfferEntity.toDto()` já existente em `ui/wishlist/WishlistUi.kt`;
  se for preciso fora da UI, mudar-lhe a visibilidade ou movê-la para `data/db/`).
- [ ] **Step 4:** testes passam.
- [ ] **Step 5: Commit** `feat(app): dados da leitura no telemóvel`.

### Task 4: Leitor de páginas e sessão

**Files:**
- Create: `app/src/main/kotlin/pt/walintel/wishlist/phone/PhonePageReader.kt`
- Create: `app/src/main/kotlin/pt/walintel/wishlist/phone/PhoneReadSession.kt`
- Test: `app/src/test/kotlin/pt/walintel/wishlist/phone/PhonePageReaderTest.kt`, `PhoneReadSessionTest.kt`

**Interfaces:**
- Consumes: Task 1 (`extractProduct`, `isChallengePage`, `toPhoneReadRequest`), Task 3 (`PhoneDueOffer`, `phoneRead`).
- Produces:
  - `sealed interface PageRead { data object Challenge; data object NoPrice; data class Read(val request: PhoneReadRequest) }`
  - `object PhonePageReader { fun read(html: String, url: String): PageRead }` — desafio primeiro; exceção
    do extrator → `NoPrice`.
  - `class PhoneReadSession(targets: List<PhoneDueOffer>, send: suspend (Long, PhoneReadRequest) -> Result<OfferDto>)`
    com `val state: StateFlow<SessionState>` e os eventos:
    `fun onPageStarted(now: Long)`, `suspend fun onSnapshot(html: String, url: String, now: Long)`,
    `fun onTick(now: Long)`, `fun skip()`, `suspend fun retry()`, `fun onManualPriceSaved()`.
  - `data class SessionState(val index: Int, val total: Int, val current: PhoneDueOffer?, val phase: Phase, val updated: Int, val failed: Int)`
    com `enum class Phase { LOADING, CHALLENGE, NO_PRICE, OTHER_PRODUCT, SENDING, UNREACHABLE, DONE }`.
- Regras da sessão (o que os testes fixam):
  - `LOADING`: `Read` → `SENDING` → envio: sucesso → `updated+1` e próxima; `ApiError.Http(422)` → `OTHER_PRODUCT`;
    `ApiError.Http(404)` → `failed+1` e próxima; `Unreachable`/`Slow` → `UNREACHABLE` (guarda o pedido).
  - `Challenge` → `CHALLENGE`; o tempo em desafio não conta para os 20 s; desafio > 2 min no total → `NO_PRICE`.
  - `onTick` com 20 s de `LOADING` desde `onPageStarted` (descontado o desafio) → `NO_PRICE`.
  - `skip()` em `NO_PRICE`/`OTHER_PRODUCT`/`UNREACHABLE`/`LOADING`/`CHALLENGE` → `failed+1` e próxima.
  - `retry()` em `UNREACHABLE` reenvia o mesmo pedido.
  - `onManualPriceSaved()` em `NO_PRICE` → `updated+1` e próxima.
  - Depois da última → `DONE`; lista vazia → `DONE` logo com `total = 0`.
- [ ] **Step 1: Testes que falham:** `PhonePageReaderTest` com HTML inventado: JSON-LD `Product` com
  `offers.price = "34.99"` e `availability = OutOfStock` → `Read(priceCents = 3499, available = false)`;
  página com «Just a moment» → `Challenge`; página sem preço → `NoPrice`; `price = 0` → `NoPrice`.
  `PhoneReadSessionTest`: um teste por regra acima, com `send` falso e relógio passado nos eventos
  (incluindo Review Focus 1, 2, 3 e 5).
- [ ] **Step 2:** testes falham.
- [ ] **Step 3: Implementar** (sem Android: classes puras, testáveis em JVM).
- [ ] **Step 4:** testes passam.
- [ ] **Step 5: Commit** `feat(app): leitor de páginas e sessão de atualização`.

### Task 5: Ecrã «Atualizar preços»

**Files:**
- Create: `app/src/main/kotlin/pt/walintel/ui/wishlist/phone/PhoneReadScreen.kt`, `PhoneReadViewModel.kt`
- Modify: `app/src/main/kotlin/pt/walintel/ui/navigation/Routes.kt` (`PhoneReadRoute`) e o sítio onde as rotas da wishlist se registam
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/test/kotlin/pt/walintel/ui/wishlist/phone/PhoneReadScreenTest.kt`, `PhoneReadViewModelTest.kt`

**Interfaces:**
- Consumes: Task 3 (`phoneTargets`, `phoneRead`, `manualPrice`), Task 4 (`PhoneReadSession`, `PhonePageReader`).
- Produces: `@Serializable data class PhoneReadRoute(val offerIds: List<Long> = emptyList()) : NavKey`
  (vazia = todas as devidas no momento em que abre).
- Desenho:
  - O ViewModel cria a sessão com `phoneTargets(route.offerIds)` e guarda-a (sobrevive à rotação).
  - O ecrã recebe um `PageHost` (interface: `load(url)`, `snapshot(): Pair<String, String>?` = HTML e URL
    atual) — em produção um `WebView` via `AndroidView` (`evaluateJavascript("document.documentElement.outerHTML")`);
    nos testes um falso. `onPageFinished` e um ciclo de 1500 ms chamam `onSnapshot`; um ciclo de 1 s chama `onTick`.
  - Topo: título «Atualizar preços», «%1$d de %2$d · %3$s» (loja), barra de progresso linear.
  - Por fase: `CHALLENGE` → faixa «Resolve a verificação da loja para continuar»; `NO_PRICE` → «Não
    consegui ler o preço» + «Escrever preço» (abre o diálogo de preço à mão existente; ao gravar,
    `onManualPriceSaved`) + «Saltar»; `OTHER_PRODUCT` → «Esta página é de outro produto» + «Saltar»;
    `UNREACHABLE` → «Sem ligação ao servidor» + «Tentar outra vez» + «Saltar»; `LOADING`/`CHALLENGE`
    mostram «Saltar» no topo.
  - `DONE`: resumo (plurais do Global Constraints) ou «Nada para atualizar», e «Fechar».
- [ ] **Step 1: Testes que falham:** ecrã com `PageHost` falso: mostra «1 de 2 · Loja Exemplo»; HTML com preço
  → envia e passa a «2 de 2»; HTML de desafio → mostra a faixa; resumo «1 atualizado · 1 falhou».
  ViewModel: recriado com o mesmo `SavedStateHandle`/instância mantém `index` (Review Focus 4).
- [ ] **Step 2:** testes falham.
- [ ] **Step 3: Implementar.** O `WebView` não altera User-Agent; `javaScriptEnabled = true`, `domStorageEnabled = true`.
- [ ] **Step 4:** testes passam.
- [ ] **Step 5: Commit** `feat(app): ecrã para atualizar preços no telemóvel`.

### Task 6: Pontos de entrada na app (oferta, aviso, «Partilhar»)

**Files:**
- Modify: `app/src/main/kotlin/pt/walintel/ui/wishlist/OfferRow.kt`, `ProductScreen.kt`
- Modify: `app/src/main/kotlin/pt/walintel/ui/wishlist/WishlistScreen.kt`, `WishlistViewModel.kt`
- Modify: `app/src/main/kotlin/pt/walintel/platform/IncomingLinks.kt` (`IncomingLink.PhoneRead`)
- Modify: `app/src/main/kotlin/pt/walintel/ui/navigation/WalIntelRoot.kt`
- Test: `ProductScreenTest.kt`, `WishlistScreenTest.kt`, `WishlistViewModelTest.kt`, `NavigationTest` existente

**Interfaces:**
- Consumes: Task 1 (`needsPhone`), Task 3 (`observePhoneDue`, `offerIdForUrl`), Task 5 (`PhoneReadRoute`).
- Produces: `data object IncomingLink.PhoneRead` (abre `PhoneReadRoute()`); extra
  `WishlistNotifier.EXTRA_PHONE_READ` reconhecido por `Intent.toIncomingLink()`.
- Comportamento:
  - `OfferRow`: botão «Atualizar» quando `needsPhone(offer)`; abre `PhoneReadRoute(listOf(offer.id))`.
  - Separador Wishlist: aviso no topo com o plural «%d preços por confirmar» e «Atualizar» quando
    `observePhoneDue` não está vazio; abre `PhoneReadRoute(ids)`.
  - «Partilhar»: quando chega `SharedUrl`, se `offerIdForUrl(url)` encontrar oferta → `PhoneReadRoute(listOf(id))`;
    senão, a folha de adicionar de hoje.
- [ ] **Step 1: Testes que falham:** botão aparece numa oferta `HTTP` a falhar e não numa `HTTP` boa; aviso
  com 2 devidas mostra «2 preços por confirmar», com 1 «1 preço por confirmar», com 0 não aparece;
  link partilhado de uma oferta existente abre o ecrã de atualizar; link novo abre a folha de adicionar;
  intent com `EXTRA_PHONE_READ` → `IncomingLink.PhoneRead`.
- [ ] **Step 2:** falham. **Step 3:** implementar. **Step 4:** passam.
- [ ] **Step 5: Commit** `feat(app): atualizar a partir da oferta, do aviso e de «Partilhar»`.

### Task 7: Widget e notificação diária

**Files:**
- Create: `app/src/main/kotlin/pt/walintel/wishlist/PhoneReadWidget.kt`
- Create: `app/src/main/res/layout/widget_phone_read.xml`, `app/src/main/res/xml/widget_phone_read_info.xml`
- Modify: `app/src/main/AndroidManifest.xml` (receiver do widget)
- Modify: `app/src/main/kotlin/pt/walintel/wishlist/WishlistSyncWorker.kt`, `WishlistNotifier.kt`
- Modify: `app/src/main/kotlin/pt/walintel/ui/settings/WishlistServerScreen.kt` (+ ViewModel): interruptor
- Test: `WishlistSyncWorkerTest.kt`, `PhoneReadWidgetTest.kt`, teste do ecrã do servidor existente

**Interfaces:**
- Consumes: Task 3 (`observePhoneDue`, definições), Task 6 (`EXTRA_PHONE_READ`).
- Produces: `object PhoneReadWidget { fun update(context: Context, count: Int) }` (+ a classe
  `PhoneReadWidgetReceiver : AppWidgetProvider` que lê a contagem do Room ao `onUpdate`);
  `fun WishlistNotifier.notifyPhoneDue(count: Int): Boolean`.
- Comportamento:
  - Widget: texto do plural ou «Preços em dia»; o widget todo abre a `MainActivity` com `EXTRA_PHONE_READ`.
    Tamanho mínimo 2×1. `update` é chamado no fim de cada `sync()` com sucesso e depois de cada `phoneRead`.
  - Notificação: no `WishlistSyncWorker`, depois de sincronizar, se `wishlistPhoneReminder` estiver ligado,
    houver ≥ 1 devida e `wishlistPhoneRemindedAt` for null ou tiver mais de 24 h → notifica (canal da
    wishlist de hoje, título com o plural, texto «Toca para os atualizar», toque com `EXTRA_PHONE_READ`) e
    grava a hora. Id de notificação fixo, para substituir a anterior.
  - Definições → Servidor da wishlist: interruptor «Lembrar preços por confirmar».
- [ ] **Step 1: Testes que falham:** worker notifica com 2 devidas e sem aviso anterior; não notifica 23 h
  depois; notifica 24 h + 1 min depois; não notifica com o interruptor desligado nem com 0 devidas.
  Widget (Robolectric): `update(context, 3)` põe «3 preços por confirmar»; `update(context, 0)` «Preços em dia».
  Interruptor grava a definição.
- [ ] **Step 2:** falham. **Step 3:** implementar. **Step 4:** passam.
- [ ] **Step 5: Commit** `feat(app): widget e lembrete dos preços por confirmar`.

### Task 8: Versão 0.7.0 e documentação

**Files:**
- Modify: `gradle.properties` (`walintel.version=0.7.0`, `walintel.versionCode=9`)
- Modify: `server/deploy/README.md` (secção «Lojas que bloqueiam o servidor»: o botão «Atualizar» no
  telemóvel; nota de que app 0.7.0 precisa do servidor 0.7.0)
- Modify: `README.md` (linha da funcionalidade, se o README lista funcionalidades)
- Modify: este plano (secção «Estado»)

- [ ] **Step 1:** atualizar os ficheiros.
- [ ] **Step 2:** gate completo (Global Constraints) → sem falhas.
- [ ] **Step 3: Commit** `chore: 0.7.0`.

## Estado

- Plano escrito; execução por subagentes (como o plano 6). Branch `plano-7-telemovel`, worktree
  `C:\Users\jbsou\Desktop\WalIntel\.claude\worktrees\plano-3-contas`. Ledger em
  `.superpowers/sdd/2026-12-05-walintel-plano-7-leitura-telemovel/progress.md`.
- Tasks 1–8 feitas e revistas (`3696a69`..`07e30b9`). Revisão final do branch: 2 importantes
  (servidor antigo falhava em silêncio; modo PHONE permanente) e 7 menores, corrigidos numa ronda
  (`3a49310`..`9de5345`), re-revisão limpa. Gate verde (1408 testes, lint sem erros).
- Decisões no fim: verificação `/info` ao abrir o ecrã; o servidor volta a tentar ofertas PHONE
  uma vez por semana (desde a última tentativa dele) e volta ao automático se conseguir;
  «Partilhar» só abre o ecrã de atualização quando a oferta precisa do telemóvel, senão abre o
  produto.
- **Próximo passo:** publicar 0.7.0 (só com autorização explícita), igual à 0.6.0: commit
  squash em `main`, tag `v0.7.0`, release com o APK; a imagem do servidor 0.7.0 sai pelo CI. Antes,
  verificação de fugas de dados reais. Depois de publicar, atualizar o servidor no Pi **antes** de
  instalar a app 0.7.0.
