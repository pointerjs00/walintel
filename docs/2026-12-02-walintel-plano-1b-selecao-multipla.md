# WalIntel — plano 1b: categorizar vários movimentos de uma vez (0.1.1)

> **Para agentes:** usar superpowers:subagent-driven-development. Ledger em
> `.superpowers/sdd/2026-12-02-walintel-plano-1b-selecao-multipla/progress.md`.

**Pedido do utilizador (depois de instalar a 0.1.0):** «Quero que dê para selecionar vários
movimentos e categorizar logo esses todos selecionados, para não ter de selecionar 1 a 1 quando
muitos são da mesma categoria.»

**Design:** `docs/2026-12-02-walintel-design.md`; a categorização de um movimento está na
Tarefa 16 do plano 1. As restrições globais do plano 1 continuam a valer
(`docs/2026-12-02-walintel-plano-1-base.md`, «Restrições globais»).

## Decisões (minhas; o utilizador delegou o design)

- **Entrar no modo de seleção:**
  - um toque longo num movimento entra no modo de seleção e seleciona esse movimento, com
    vibração;
  - no modo de seleção, um toque seleciona ou desseleciona;
  - voltar, ou ✕, sai do modo.
- **Barra de seleção:** substitui o título de Movimentos enquanto há seleção. Mostra ✕,
  `"%d selecionado"` / `"%d selecionados"` (plurais), «Selecionar tudo» (junta os movimentos
  visíveis com o filtro atual) e o botão principal «Categorizar».
  - A pesquisa e os filtros continuam a funcionar, e a seleção mantém-se ao mudar de filtro. Dá
    para pesquisar «UBER», selecionar tudo e categorizar.
- **Linha selecionada:** o avatar troca para um círculo com ✓ na cor da marca, com um cross-fade
  do `motionScheme`, e a linha fica com um fundo tingido. A semântica passa a `selected` e
  `toggleable`, e o toque longo tem `onLongClickLabel` «Selecionar».
- **«Categorizar»:** abre o `CategoryPickerSheet` existente, com «Nova». Ao escolher a categoria:
  - todos os selecionados passam a essa categoria como manuais, numa só transação;
  - **se todos os selecionados tiverem a mesma sugestão de regra** (o mesmo texto e campo,
    `RuleLearner.suggestion`), aparece a pergunta da Tarefa 16 com o N dos outros que mudariam
    (sem contar os selecionados): «Sim, sempre» cria ou reaponta a regra aprendida e reaplica as
    regras; «Só estes» não cria regra;
  - com sugestões diferentes, ou sem nenhuma, não há pergunta.
- **No fim:** sai do modo de seleção, vibra com `HapticFeedbackType.Confirm` e mostra a snackbar
  `"%d movimento categorizado"` / `"%d movimentos categorizados"` com a ação «Desfazer»:
  - «Desfazer» repõe, numa só transação, a categoria e o `categoryManual` anteriores de cada
    movimento;
  - se a ação criou uma regra, apaga-a; se reapontou uma regra, repõe-lhe a categoria, a
    prioridade e a origem;
  - no fim, reaplica as regras.
- **Versão:** passa a `versionName "0.1.1"`, `versionCode 2`, para instalar por cima da 0.1.0.

---

### Tarefa 1: Seleção múltipla em Movimentos

**Ficheiros:**
- Modificar `ui/transactions/{TransactionsScreen.kt,TransactionsViewModel.kt,TransactionRow.kt}`,
  `categorizing/RuleLearner.kt`, `res/values/strings.xml` e `app/build.gradle.kts` (a versão).
- Criar `ui/transactions/SelectionBar.kt`. Se o `TransactionsScreen.kt` (548 linhas) crescer muito,
  tirar o modo de seleção para um ficheiro próprio.
- Testes em `app/src/test/kotlin/pt/walintel/{categorizing/RuleLearnerTest.kt,ui/transactions/SelectionTest.kt}`
  e capturas.

**Interfaces (produz):**
- No `RuleLearner`:
  - `suspend fun categorizeMany(txIds: Set<Long>, categoryId: Long, rule: RuleSuggestion?): BulkResult`,
    com `data class BulkResult(val changed: Int, val others: Int, val undo: BulkUndo)`.
    `changed` = os selecionados que mudaram; `others` = os que mudaram por causa da regra.
    Tudo numa transação, pelo `thenReapply`.
  - `suspend fun undo(u: BulkUndo)`, também numa transação, com reaplicação no fim.
- `fun commonSuggestion(txs: List<TransactionEntity>): RuleSuggestion?`: a sugestão comum, ou
  `null`.
- `countSimilar(s, excludeIds: Set<Long>, targetCategoryId)` (ou um overload) para o N da pergunta,
  sem contar os selecionados.
- `TransactionsViewModel`: `selection: StateFlow<Set<Long>>`, `toggle(id)`,
  `startSelection(id)`, `selectAllVisible()`, `clearSelection()`, e o fluxo de categorizar com a
  pergunta e o «Desfazer».

- [ ] **Passo 1: testes que falham.**
  - **RuleLearner:**
    - `categorizeMany` com 3 movimentos de comerciantes diferentes: os 3 ficam nessa categoria
      e manuais, e não se cria nenhuma regra;
    - com 3 `PADARIA AURORA` selecionados de 5 e uma regra: os 5 mudam e `others == 2`;
    - `undo` repõe as categorias e os manuais anteriores e apaga a regra criada;
    - um movimento manual fora da seleção nunca muda.
  - **Ecrã (`SelectionTest`):**
    - um toque longo mostra «1 selecionado»; tocar noutro mostra «2 selecionados»; voltar sai;
    - «Selecionar tudo» com o filtro «Por classificar» seleciona só esses;
    - «Categorizar» → Supermercado: sem pergunta quando os comerciantes diferem, a snackbar diz
      «3 movimentos categorizados» e «Desfazer» repõe;
    - com o mesmo comerciante aparece a pergunta e o N dos outros.
  - **Capturas:** a lista em modo de seleção, em escuro e em claro.
- [ ] **Passo 2:** implementar e correr
  `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` → PASSA. Gravar
  e ver as capturas.
- [ ] **Passo 3:** commit `feat(ui): selecionar vários movimentos e categorizar de uma vez`.
- [ ] **Passo 4:** `./gradlew :app:packageRelease` → `dist/WalIntel-0.1.1.apk`, para o utilizador
  instalar por cima.

## Estado

- Tarefa 1 feita e revista (`4975d71`). Saiu na 0.1.1, que é o commit `3dfc59b` do `main` e a
  release v0.1.1.
- Pequenos acertos registados para um próximo polimento: escrita em lote com «Selecionar tudo»
  em muitos movimentos, «Desfazer» ao rodar o ecrã e anúncios do leitor de ecrã.
