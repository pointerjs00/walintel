# Procurar no telemóvel — plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** «Procurar no telemóvel» no produto abre a pesquisa da Worten, FNAC, Darty e PCDiga no
browser interno; o utilizador toca no produto certo e a app adiciona a oferta já com preço (0.8.0).

**Architecture:** `:core` ganha as lojas e os endereços de pesquisa; `:server` ganha
`POST /api/v1/products/{id}/offers/phone` (cria a oferta com uma leitura `PHONE`); `:app` ganha uma
sessão pura de pesquisa e um ecrã que reutiliza o `PageHost`/`WebView`, a verificação do servidor e
o `PhonePageReader` da 0.7.0.

**Tech Stack:** o de hoje; **nenhuma biblioteca nova**.

**Spec:** `docs/2026-12-05-walintel-pesquisa-telemovel-design.md` (e, onde não contrariar,
`docs/2026-12-05-walintel-leitura-telemovel-design.md`).

## Global Constraints

- **Sem leitura escondida nem disfarce** (como na 0.7.0): `WebView` visível, só depois de um toque,
  User-Agent e definições por omissão (só `javaScriptEnabled` e `domStorageEnabled`), sem proxies,
  nada lido nem carregado com a app fora de RESUMED.
- **Dinheiro em cêntimos (`Long`).** **Dados financeiros nunca chegam ao servidor.**
- **API:** `API_VERSION = 3`; pedido novo `POST /api/v1/products/{id}/offers/phone` com token.
- **Lojas, por esta ordem:** Worten, FNAC, Darty, PCDiga. Endereços:
  - Worten `https://www.worten.pt/search?query=<q>`;
  - FNAC `https://www.fnac.pt/SearchResult/ResultList.aspx?Search=<q>`;
  - Darty `https://www.darty.pt/`; PCDiga `https://www.pcdiga.com/`.
  `<q>` codificado com `URLEncoder` UTF-8. Pesquisa = marca + « » + nome (sem repetir a marca se o
  nome já começar por ela, sem diferenciar maiúsculas).
- **Leitura da página:** ao terminar de carregar e de **1500 ms** em 1500 ms, fora da thread principal
  (como na 0.7.0); sem limite de tempo.
- **Testes sem rede nem browser**; dados inventados («Teclado Exemplo K1», «Loja Exemplo»); nunca o
  nome «João».
- **Nunca abrir, ler, listar ou imprimir** `descarga.xls`, qualquer `*.xls` real ou `amostras_reais/`.
  **Nunca `git stash`.**
- **Gate:** `JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew -q :core:test
  :server:test :app:testDebugUnitTest :app:lintDebug` sem falhas e sem `Error:` em
  `app/build/reports/lint-results-debug.txt`.
- **App:** `0.8.0`, `versionCode = 10`. Room continua na `version = 4`.
- **Commits:** autor «João Sousa» `<278809396+pointerjs00@users.noreply.github.com>`, trailer
  `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Nunca `git push`.
- **Textos (pt-PT, por tu, `strings.xml`), fixos:**
  - produto: «Procurar no telemóvel»;
  - ecrã: título «Procurar noutras lojas»; «%1$s · %2$d de %3$d»;
    «Toca no produto certo. Quando abrir, eu leio o preço.»; «Pesquisa copiada: %s»; «Seguinte»;
  - cartão: «Adicionar esta oferta?»; «%1$s · %2$s»; «Adicionar»; «Não é este»;
  - fim: plurais «1 loja adicionada» / «%d lojas adicionadas»; «Nenhuma loja adicionada»; «Fechar»;
    sem lojas: «Já tens todas estas lojas»;
  - reutilizar da 0.7.0: «Resolve a verificação da loja para continuar», «Sem ligação ao servidor»,
    «Tentar outra vez», as mensagens da verificação do servidor.
  - servidor: 422 «Esta página é de outro produto»; 409 «Já disseste que esta oferta não é o mesmo produto».

## Review Focus

1. **Página de resultados com dados de produto:** o cartão pode aparecer numa lista; «Não é este»
   esconde-o até o URL mudar e não volta para o mesmo URL. Teste na Task 4.
2. **Mesma oferta já existente** (o utilizador já tinha colado o link): 200 com a leitura gravada, sem
   duplicar. Testes nas Tasks 2 e 4.
3. **A página muda enquanto o pedido está a ir** (o utilizador toca noutro produto): o resultado do
   envio aplica-se à loja/página de onde veio, e o cartão não reaparece para a página antiga. Teste
   na Task 4.
4. **App em segundo plano a meio:** nada lido nem carregado; ao voltar, continua na mesma loja. Teste
   na Task 5.
5. **Todas as lojas já presentes:** «Já tens todas estas lojas», sem carregar páginas; o botão do
   produto fica escondido. Testes nas Tasks 3 e 5.

---

### Task 1: Lojas e pesquisa em `:core`

**Files:**
- Create: `core/src/main/kotlin/pt/walintel/core/wishlist/PhoneSearch.kt`
- Modify: `core/src/main/kotlin/pt/walintel/core/wishlist/Api.kt` (`API_VERSION = 3`)
- Test: `core/src/test/kotlin/pt/walintel/core/wishlist/PhoneSearchTest.kt` (+ testes que fixem a versão)

**Interfaces:**
- Produces:
  - `val PHONE_SEARCH_STORES: List<String> = listOf("Worten", "FNAC", "Darty", "PCDiga")` (nomes iguais aos de `storeNameFor`).
  - `fun phoneSearchUrl(store: String, query: String): String`
  - `fun phoneSearchQuery(name: String, brand: String?): String`
  - `fun phoneSearchStoresFor(existingOfferStores: Collection<String>): List<String>` (ordem fixa, sem as presentes).
- [ ] **Step 1: Testes que falham:** Worten com «Teclado Exemplo K1» → `https://www.worten.pt/search?query=Teclado+Exemplo+K1`;
  FNAC idem com `Search=`; Darty e PCDiga → página inicial; acentos codificados («Rádio» → `R%C3%A1dio`);
  `phoneSearchQuery("Teclado K1", "Exemplo")` = «Exemplo Teclado K1»; `phoneSearchQuery("Exemplo Teclado K1", "exemplo")`
  = «Exemplo Teclado K1»; marca null → só o nome; `phoneSearchStoresFor(listOf("FNAC"))` = Worten, Darty, PCDiga;
  `storeNameFor` de cada endereço devolve a própria loja. Ajustar testes que fixem `API_VERSION` 2 → 3 (e «mais novo» → 4).
- [ ] **Step 2:** falham. **Step 3:** implementar. **Step 4:** `:core:test :server:test :app:testDebugUnitTest` verdes.
- [ ] **Step 5: Commit** `feat(core): lojas e pesquisa no telemóvel`.

### Task 2: `POST /products/{id}/offers/phone` no servidor

**Files:**
- Modify: `server/src/main/kotlin/pt/walintel/server/Api.kt`, `WishlistService.kt`
- Test: `server/src/test/kotlin/pt/walintel/server/WishlistServiceTest.kt`, `ApiTest.kt`

**Interfaces:**
- Consumes: Task 1; `PhoneReadRequest` e `recordPhoneRead` da 0.7.0.
- Produces: `sealed interface PhoneOfferResult { data class Created(val offer: OfferDto); data class Updated(val offer: OfferDto); data object DifferentProduct; data object Rejected }`;
  `suspend fun WishlistService.addPhoneOffer(productId: Long, req: PhoneReadRequest): PhoneOfferResult`;
  rota → 201 / 200 / 422 / 409 / 404 / 400 (corpos `OfferDto` ou `ErrorDto` com os textos do Global Constraints).
- [ ] **Step 1: Testes que falham:** cria oferta `CONFIRMED`, `mode = PHONE`, loja «FNAC» para
  `https://www.fnac.pt/teclado-exemplo-k1/a123`, com ponto de preço; produto com GTIN e pedido com outro GTIN → 422,
  nada criado; oferta já existente com o mesmo URL canónico (com `utm_source`) → 200 e a leitura gravada nela,
  sem segunda oferta; oferta rejeitada → 409; preço 0 → 400; produto inexistente → 404; sem token → 401;
  `refreshProduct` não lê a oferta criada (é `PHONE`).
- [ ] **Step 2:** falham. **Step 3:** implementar dentro de `synchronized(store)` como `recordPhoneRead`
  (criar com `upsertOffer(…, OfferOrigin.ORIGIN, OfferState.CONFIRMED)`, depois `recordRead(…, ReadMode.PHONE, null)`, `recomputeLocked`).
- [ ] **Step 4:** `:server:test` verde. **Step 5: Commit** `feat(server): adicionar ofertas encontradas no telemóvel`.

### Task 3: Dados da app

**Files:**
- Modify: `app/src/main/kotlin/pt/walintel/wishlist/WishlistApi.kt`, `WishlistRepository.kt`
- Test: `WishlistApiTest.kt`, `WishlistRepositoryTest.kt`

**Interfaces:**
- Consumes: Tasks 1–2.
- Produces:
  - `suspend fun WishlistApi.addPhoneOffer(config: ServerConfig, productId: Long, request: PhoneReadRequest): OfferDto` (201 e 200 → `OfferDto`; 422/409 → `ApiError.Http` com a mensagem).
  - `suspend fun WishlistRepository.addPhoneOffer(productId: Long, request: PhoneReadRequest): Result<OfferDto>` (grava a oferta na cópia Room, `polling.kick()`, atualiza o widget como `phoneRead`).
  - `data class PhoneSearchTarget(val productId: Long, val productName: String, val query: String, val stores: List<String>)`
  - `suspend fun WishlistRepository.phoneSearchTarget(productId: Long): PhoneSearchTarget?` (null se o produto não existir; `stores` = `phoneSearchStoresFor` das lojas com oferta não rejeitada).
  - `fun WishlistRepository.observePhoneSearchStores(productId: Long): Flow<List<String>>` (para mostrar/esconder o botão).
- [ ] **Step 1: Testes que falham:** API 201 e 200 → `OfferDto`, 422 → `ApiError.Http(422, "Esta página é de outro produto")`;
  repositório grava a oferta na cópia; `phoneSearchTarget` com ofertas FNAC (confirmada) e Worten (rejeitada) →
  `stores` = Worten, Darty, PCDiga; com as quatro presentes → lista vazia; query = `phoneSearchQuery`.
- [ ] **Step 2–4:** falham → implementar → passam. **Step 5: Commit** `feat(app): dados da pesquisa no telemóvel`.

### Task 4: Sessão de pesquisa

**Files:**
- Create: `app/src/main/kotlin/pt/walintel/wishlist/phone/PhoneSearchSession.kt`
- Test: `app/src/test/kotlin/pt/walintel/wishlist/phone/PhoneSearchSessionTest.kt`

**Interfaces:**
- Consumes: Task 3 (`PhoneSearchTarget`, `addPhoneOffer`); `PageRead`/`readPageOffMain` da 0.7.0.
- Produces: `class PhoneSearchSession(target: PhoneSearchTarget, read: suspend (String, String) -> PageRead = readPageOffMain, send: suspend (PhoneReadRequest) -> Result<OfferDto>)` com
  `val state: StateFlow<SearchState>` e eventos `suspend fun onSnapshot(storeIndex: Int, html: String, url: String)`,
  `suspend fun add()`, `fun notThis()`, `fun next()`, `suspend fun retry()`, `fun onPause()`, `fun onResume()`;
  `data class SearchState(val index: Int, val total: Int, val store: String?, val searchUrl: String?, val phase: SearchPhase, val candidate: Candidate?, val added: Int, val message: String?)`;
  `data class Candidate(val url: String, val name: String?, val priceCents: Long, val request: PhoneReadRequest)`;
  `enum class SearchPhase { BROWSING, CHALLENGE, SENDING, UNREACHABLE, DONE }`.
- Regras (o que os testes fixam):
  - `onSnapshot` com `storeIndex` diferente do atual, em pausa, ou fora de BROWSING/CHALLENGE → ignorado
    (re-verificado depois da leitura fora da thread principal).
  - `Challenge` → CHALLENGE; `Read` → BROWSING com `candidate` (exceto se o URL estiver na lista «Não é este»
    desta loja); `NoPrice` → BROWSING sem `candidate`.
  - `notThis()` guarda o URL do candidato e limpa-o; o mesmo URL nunca mais gera cartão nesta loja.
  - `add()`: SENDING → sucesso: `added+1` e próxima loja; `Http(422)` → BROWSING, candidato descartado e o URL
    guardado como «Não é este», `message` = texto do servidor; outro `Http` (409, 4xx) → BROWSING com `message`;
    `Unreachable`/`Slow`/outros → UNREACHABLE com o pedido guardado; `retry()` reenvia.
  - `next()` → próxima loja (limpa candidato e mensagem); depois da última → DONE. Lista vazia → DONE logo.
- [ ] **Step 1: Testes que falham:** um por regra, incluindo Review Focus 1, 2 (envio responde 200 → conta como
  adicionada) e 3 (snapshot da loja anterior chega depois de `next()`).
- [ ] **Step 2–4.** **Step 5: Commit** `feat(app): sessão da pesquisa no telemóvel`.

### Task 5: Ecrã «Procurar noutras lojas» e botão no produto

**Files:**
- Create: `app/src/main/kotlin/pt/walintel/ui/wishlist/phone/PhoneSearchScreen.kt`, `PhoneSearchViewModel.kt`
- Modify: `Routes.kt` (`PhoneSearchRoute(productId: Long)`), `WalIntelRoot.kt`, `ui/wishlist/ProductScreen.kt` (+ ViewModel), `strings.xml`
- Test: `PhoneSearchScreenTest.kt`, `PhoneSearchViewModelTest.kt`, `ProductScreenTest.kt`, `RoutesTest.kt`

**Interfaces:**
- Consumes: Task 3, Task 4; da 0.7.0: `PageHost` (e a versão `WebView`), a verificação do servidor de
  `PhoneReadViewModel` (`checkServer`, `ServerCheckScreen` — **extrair para partilhar, não duplicar**), os loops
  gated por RESUMED de `PhoneReadScreen`.
- Comportamento:
  - ViewModel: verifica o servidor, depois `phoneSearchTarget(productId)` e cria a sessão (sobrevive à rotação).
  - Ao abrir cada loja: `host.load(searchUrl)` (só em RESUMED, como na 0.7.0 F3) e copia a `query` para a área de
    transferência (`ClipboardManager`), mostrando «Pesquisa copiada: %s».
  - Topo: título, «%1$s · %2$d de %3$d», dica, «Seguinte». Faixa de desafio da 0.7.0 em CHALLENGE.
  - Cartão em baixo quando há `candidate`: «Adicionar esta oferta?», «%1$s · %2$s» (nome ou loja · preço
    formatado como no resto da app), «Adicionar» / «Não é este». Indicador durante SENDING. `message` em snackbar.
  - UNREACHABLE: «Sem ligação ao servidor» + «Tentar outra vez» + «Seguinte».
  - DONE: resumo (plurais) ou «Nenhuma loja adicionada»; sem lojas: «Já tens todas estas lojas»; «Fechar».
  - Produto: botão «Procurar no telemóvel» junto de «Adicionar outra loja», visível só com
    `observePhoneSearchStores` não vazio; abre `PhoneSearchRoute(productId)`.
- [ ] **Step 1: Testes que falham:** com `PageHost` falso: «Worten · 1 de 3», carrega o URL de pesquisa e copia a
  pesquisa; página com preço → cartão com nome e preço; «Adicionar» → passa a «FNAC · 2 de 3»; «Não é este» esconde;
  «Seguinte» avança; resumo «1 loja adicionada»; sem lojas → «Já tens todas estas lojas» sem `load`; em segundo plano
  não carrega nem lê e, ao voltar, continua na mesma loja (Review Focus 4); botão do produto visível/escondido.
- [ ] **Step 2–4.** **Step 5: Commit** `feat(app): procurar noutras lojas no telemóvel`.

### Task 6: Versão 0.8.0 e documentação

**Files:** `gradle.properties` (`0.8.0`, `10`); `README.md` (frase da wishlist: FNAC, Darty, PCDiga e Worten
encontram-se com «Procurar no telemóvel»); `server/deploy/README.md` (secção das lojas que bloqueiam: a Worten
também, e «Procurar no telemóvel»; app 0.8.0 precisa do servidor 0.8.0).

- [ ] **Step 1:** atualizar. **Step 2:** gate completo verde. **Step 3: Commit** `chore: 0.8.0`.

## Estado

- Plano escrito; execução por subagentes. Branch `plano-8-pesquisa` (a partir de `plano-7-telemovel`
  6c110c9), worktree `C:\Users\jbsou\Desktop\WalIntel\.claude\worktrees\plano-3-contas`. Ledger em
  `.superpowers/sdd/2026-12-05-walintel-plano-8-pesquisa-telemovel/progress.md`.
- Tasks 1–6 feitas e revistas (`e5172f4`..`137dc63`). Revisão final: «Voltar» fechava a pesquisa
  (importante) e 6 menores, corrigidos em `8ecda3e`..`a24c2e0`; a re-revisão achou que «Voltar» ainda
  podia entrar nas páginas da loja anterior, corrigido em `d635f7f` (limite do histórico por loja).
  Re-revisão limpa. Gate verde (core 276, server 130, app 1093; lint sem erros).
- **Para o próximo plano:** extrair o «motor» partilhado de carregar/ler só em RESUMED (hoje
  repetido em `PhoneReadScreen` e `PhoneSearchScreen`); não perder a página ao rodar o ecrã; snackbar
  por cima do cartão.
- **Próximo passo:** publicar 0.8.0 só com autorização explícita, como a 0.7.0; atualizar o servidor
  no Pi antes da app.
