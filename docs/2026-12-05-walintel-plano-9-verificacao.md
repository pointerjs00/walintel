# Verificação das lojas no browser interno — plano 0.8.1

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development. Steps use checkbox (`- [ ]`) syntax.

**Goal:** a Worten (e outras lojas com sistemas anti-robôs) funciona no browser interno: o aviso
«Resolve a verificação» só aparece com uma verificação a sério, a verificação da loja desenha-se e
pode ser resolvida pelo utilizador, e há uma saída pelo Chrome se mesmo assim não der.

## Desenho (aprovado pelo utilizador: «Corrijo e publico a 0.8.1?» → «sim»)

**Causa observada (captura do utilizador, 0.8.0):** a página de resultados da Worten carregou, mas a
app mostrou «Resolve a verificação da loja para continuar», e um painel branco vazio cobria a página
escurecida, sem nada para resolver.
- `isChallengePage` procura `datadome` no HTML. Esse texto está em **todas** as páginas da Worten
  (é a etiqueta do sistema anti-robôs), por isso dá falso positivo. O mesmo falso positivo afeta a
  leitura de ofertas Worten no servidor (`ProductReader`), no «Atualizar» do telemóvel
  (`PhonePageReader`) e o erro «página de desafio» que o servidor regista na pesquisa da Worten.
- O painel branco é, muito provavelmente, a verificação da Worten servida noutro domínio. O
  `WebView` bloqueia por omissão os cookies de terceiros; o Chrome não. Sem eles, a verificação não
  se desenha.

**Decisões:**
1. **Verificação = página sem dados de produto e com sinal forte.** Com preço legível, a página
   **nunca** é verificação. Isto aplica-se ao `PhonePageReader` e ao `ProductReader`, que passam a
   tentar primeiro o preço. Os sinais fortes passam a ser:
   - título (`<title>`) com «just a moment», «attention required», «access denied» ou «verificação»;
   - um `iframe` cujo `src` contém `captcha-delivery.com`;
   - `cf-chl`.

   Deixa de contar `datadome` solto e «access denied» fora do título.
2. **Cookies de terceiros aceites no browser interno**, só nele:
   `CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)`. É o comportamento do
   Chrome; não muda o User-Agent nem esconde nada. A regra «cookies por omissão» dos planos 7 e 8 é
   alterada aqui com este fundamento.
3. **«Abrir no Chrome»** no ecrã «Procurar noutras lojas»: abre o endereço atual da página (ou o de
   pesquisa da loja) no browser do telemóvel (`Intent.ACTION_VIEW`). **Partilhar → WalIntel** um
   link de produto enquanto «Procurar noutras lojas» está aberto junta-o **a esse produto**, pelo
   `POST /products/{id}/offers` que já existe. O servidor tenta ler. Se não conseguir, a oferta
   fica sem preço, com «Atualizar» ou «Escrever preço». A loja avança se o link for da loja atual.
   Mensagens: «Oferta adicionada: %s» e, em erro, o texto do servidor.

**Sem mudança de API** (`API_VERSION` continua 3): a app 0.8.1 funciona com o servidor 0.8.0. O
servidor é republicado só para a leitura e a pesquisa da Worten deixarem de dar falso positivo.

## Global Constraints

- As da 0.8.0 (`docs/2026-12-05-walintel-plano-8-pesquisa-telemovel.md`), exceto a dos cookies, que
  passa a: **cookies de terceiros aceites no `WebView` do browser interno**. O resto mantém-se: o
  User-Agent fica o de origem, sem proxies, nada em segundo plano, a página sempre à vista.
- **Versão:** `0.8.1`, `versionCode = 11`.
- **Textos novos (pt-PT):** «Abrir no Chrome»; «Oferta adicionada: %s».
- **Testes:** sem rede, com HTML inventado. Nunca abrir `descarga.xls`, nenhum `*.xls` e nada em
  `amostras_reais/`. Nunca `git stash`.
- **Gate:** como no plano 8.
- **Commits:** como no plano 8, com acentos no corpo.

## Review Focus

1. **Página de produto Worten com a etiqueta DataDome e JSON-LD com preço** → lê-se o preço, sem
   «verificação». Coberto pelas Tasks 1 e 2.
2. **Página de verificação Cloudflare/DataDome** (título ou `iframe captcha-delivery.com`, sem preço)
   → continua a ser verificação. Coberto pela Task 1.
3. **Partilha recebida sem «Procurar noutras lojas» aberto** → o fluxo de hoje não muda. Coberto
   pela Task 3.

---

### Task 1: Verificação mais estrita em `:core` e leitura com preço primeiro

**Files:**
- `core/.../wishlist/Stores.kt` (`isChallengePage`)
- `app/.../wishlist/phone/PhonePageReader.kt`
- `server/.../read/ProductReader.kt`
- Os respetivos testes.

**Steps:**
- [ ] **Step 1 — testes:**
  - `isChallengePage`:
    - HTML normal com `<script src="https://js.datadome.co/tags.js">` → false;
    - `<title>Just a moment...</title>` → true;
    - `<title>Access Denied</title>` → true;
    - «access denied» só no corpo de uma página de produto → false;
    - `<iframe src="https://geo.captcha-delivery.com/captcha/...">` → true;
    - `cf-chl` → true.
  - `PhonePageReader`: produto com JSON-LD e preço, com a etiqueta DataDome e um `iframe`
    captcha-delivery → `Read`; o mesmo sem preço → `Challenge`.
  - `ProductReader`: página 200 com preço e etiqueta DataDome → `Ok`.
- [ ] **Step 2:** implementar. Ler o título com jsoup ou com uma regex simples.
- [ ] **Step 3:** `:core:test :server:test :app:testDebugUnitTest` verdes.
- [ ] **Step 4:** commit.

### Task 2: Cookies de terceiros, «Abrir no Chrome» e partilha para o produto em pesquisa

**Files:**
- `app/.../ui/wishlist/phone/PageHost.kt`, `PhoneSearchScreen.kt`, `PhoneSearchViewModel.kt`
- `platform/IncomingLinks.kt` e/ou `ui/navigation/WalIntelRoot.kt`
- `wishlist/WishlistRepository.kt` (reutilizar `addOffer(productId, url)`)
- `strings.xml`
- Testes.

**Steps:**
- [ ] **Step 1 — testes:**
  - `WebViewPageHost` liga os cookies de terceiros. Testar por uma função isolada se o Robolectric
    não deixar verificar diretamente.
  - «Abrir no Chrome» lança `ACTION_VIEW` com o endereço atual. Usar uma lambda injetável.
  - Com `PhoneSearchRoute(7)` no topo, um `SharedUrl` chama `addOffer(7, url)` e não abre a folha de
    adicionar. Se for da loja atual, avança para a loja seguinte e soma a «lojas adicionadas».
  - Mostra «Oferta adicionada: Worten».
  - Sem esse ecrã aberto, o fluxo de partilha não muda.
- [ ] **Step 2:** implementar. A `PhoneReadScreen` usa o mesmo `WebViewPageHost`, por isso também
  passa a aceitar cookies de terceiros; isso é pretendido.
- [ ] **Step 3:** testes da app e lint verdes.
- [ ] **Step 4:** commit.

### Task 3: Versão 0.8.1 e documentação

- [ ] `gradle.properties` → `0.8.1` / `11`.
- [ ] `server/deploy/README.md`: uma frase. Se a verificação da loja não aparecer dentro da app,
  usa «Abrir no Chrome» e partilha o link do produto com o WalIntel.
- [ ] Gate completo verde.
- [ ] Commit `chore: 0.8.1`.

## Estado

- Branch `plano-9-verificacao` (de `plano-8-pesquisa` 1973072). Ledger em
  `.superpowers/sdd/2026-12-05-walintel-plano-9-verificacao/progress.md`.
- Tasks 1–3 feitas e revistas (`72c0770`, `1cee754`+`6c003b6`, `0205def`); revisão final: pronta.
- **Para a próxima:** só encaminhar uma partilha para a pesquisa se não estiver no fim e se
  «Abrir no Chrome» tiver sido usado nela; 409 de uma partilha da loja atual avança; teste do
  `SearchAdapter` com página sem resultados e comentário desatualizado; README a referir
  «Abrir no Chrome» e a compatibilidade 0.8.0↔0.8.1.
