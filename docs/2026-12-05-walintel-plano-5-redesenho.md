# Redesenho da estrutura e navegação — plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Reorganizar a navegação e os cinco ecrãs principais (Início, Movimentos, Detalhe,
Análise, Categoria) segundo o design aprovado (0.5.0).

**Architecture:**
- Os cálculos novos são funções puras em `core/analysis`, com testes unitários.
- Os ecrãs continuam em Compose com os ViewModels atuais, estendidos com os dados novos.
- A barra flutuante dá lugar à `NavigationBar` do Material 3.
- A Análise passa a ter uma vista geral e uma rota nova para as páginas de detalhe, que
  reutilizam as secções atuais.
- Os componentes visuais novos ficam em `ui/components` e entram no catálogo de design.

**Tech Stack:** Kotlin, Jetpack Compose, Material3 1.5.0 (Expressive), Navigation 3, Hilt,
Room, Robolectric e Roborazzi.

**Spec:** `docs/2026-12-05-walintel-redesenho-design.md`

## Global Constraints

- **Esquema e dependências:** sem alterações ao esquema da base de dados (sem migração) e sem
  dependências novas.
- **Textos:** pt-PT, a tratar por tu, todos em `strings.xml`. Os textos fixos são:
  - «Para rever»;
  - «%d por classificar»;
  - «%d entradas por ligar» / «1 entrada por ligar»;
  - «Importar extrato»;
  - «Tudo revisto · último extrato a %s»;
  - «Gastaste»;
  - «Entrou %1$s · Sobrou %2$s»;
  - «Categorias»;
  - «Ver todas (%d)»;
  - «Recentes»;
  - «Ver todos»;
  - «%1$s deve-te %2$s» / «Deves %2$s a %1$s»;
  - «Mais detalhes»;
  - «Regra: «%1$s» → %2$s»;
  - «Editar»;
  - «Nesta loja»;
  - «%1$d× este mês · %2$s»;
  - «A tua parte»;
  - «Falta receber»;
  - «Mudar categoria»;
  - «Ligar a uma despesa»;
  - «É de outra pessoa»;
  - «Ver todos nesta loja»;
  - «Gastos»;
  - «Fixos»;
  - «Acertos»;
  - «Saldo»;
  - «Dicas»;
  - «Sem dados neste mês»;
  - «Tudo acertado»;
  - «%1$s €/mês · %2$d ativos»;
  - «Orçamento»;
  - «Disponível»;
  - «Passaste %s»;
  - «Por dia até ao fim»;
  - «Média de 6 meses»;
  - «Ritmo do mês»;
  - «Vais acabar em ~%s»;
  - «Onde mais gastas»;
  - «Cartão refeição».
- **Valores dos cálculos:**
  - a projeção só aparece a partir do dia 5 (`PROJECTION_FROM_DAY = 5`);
  - o anel usa a cor de aviso a partir de 85% (`RING_WARNING_PERCENT = 85`) e a de excesso
    acima de 100%;
  - o Início mostra 3 recentes, 4 categorias na grelha e até 2 saldos com pessoas;
  - «Onde mais gastas» mostra 3 lojas;
  - «Nesta loja» mostra 6 meses e só aparece com gasto em pelo menos 2 deles.
- **Interação:** áreas de toque de pelo menos 48 dp. Cada gráfico tem `contentDescription` com
  os números.
- **Temas:** os dois funcionam e o escuro é o predefinido. Texto sobre cartões de destaque com
  contraste de pelo menos 4,5:1.
- **Versão:** `versionName "0.5.0"`, `versionCode 7`.
- **Dados de teste e documentos:** só dados inventados. Nunca dados reais, nunca o nome
  próprio do utilizador. Usar «Mãe», «Pai», «Loja Exemplo» e semelhantes.
- **Gate antes de cada commit:**
  `JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew -q :core:test :app:testDebugUnitTest :app:lintDebug`.
- **Capturas:** regravam-se com `:app:recordRoborazziDebug --tests <classe>`. Só se fazem
  commit das capturas dos ecrãs que a tarefa mudou. As outras que mudarem por acidente
  repõem-se com `git checkout --`.

## Review Focus

- **Mudar de mês no Início** atualiza o «Para rever», os destaques, a grelha e as recentes
  para esse mês. Um mês sem movimentos mostra o estado vazio atual, sem cartões órfãos.
- **Categoria sem orçamento** não mostra anel, «Disponível» nem «Por dia até ao fim» (a
  projeção mantém-se, como no design). Uma categoria de rendimento ou neutra também não mostra
  projeção. Nenhum destes casos rebenta com divisão por zero.
- **Mês passado na Categoria:** a projeção e «Por dia até ao fim» não aparecem. O ritmo mostra
  o mês inteiro.
- **Detalhe de uma entrada (crédito):** mostra «Ligar a uma despesa» e não mostra «Nesta loja»
  quando não há saídas nessa loja. Uma despesa dividida continua a permitir desligar, mudar a
  parte e limpar a pessoa.
- **Voltar:** voltar de uma página de detalhe da Análise regressa à vista geral no mesmo mês, e
  escolher outro separador nunca empilha páginas.

---

### Task 1: Cálculos novos em `core`

**Files:**
- Create: `core/src/main/kotlin/pt/walintel/core/analysis/Projection.kt`
- Modify: `core/src/main/kotlin/pt/walintel/core/analysis/Series.kt`, `Merchants.kt`
- Test: `core/src/test/kotlin/pt/walintel/core/analysis/ProjectionTest.kt`, `SeriesTest.kt`, `MerchantsTest.kt`

**Interfaces:**
- Produces:
  - `fun categoryDailyCumulative(ms: List<Movement>, categoryId: Long, month: YearMonth): List<Long>`
    (o mesmo que `dailyCumulativeSpend`, só desta categoria);
  - `const val PROJECTION_FROM_DAY = 5`;
  - `fun monthEndProjection(spentCents: Long, day: Int, daysInMonth: Int): Long?`, que devolve
    null se `day < PROJECTION_FROM_DAY` e senão `spent / day × daysInMonth` arredondado ao euro
    (múltiplo de 100, HALF_UP);
  - `fun perDayLeft(limitCents: Long, spentCents: Long, daysLeft: Int): Long?`, que devolve
    null se `spent >= limit` ou `daysLeft <= 0` e senão `(limit − spent) / daysLeft` HALF_UP;
  - `fun merchantMonthly(ms: List<Movement>, key: String, endMonth: YearMonth, count: Int = 6): List<MonthTotal>`,
    o gasto (`spendCents`) por mês do grupo `counterpartKey() == key`, do mais antigo para o
    mais recente;
  - `fun topMerchantsIn(ms: List<Movement>, categoryId: Long, month: YearMonth, n: Int = 3): List<MerchantTotal>`,
    o `topMerchants` limitado aos movimentos desta categoria.

- [ ] **Step 1: Testes a falhar**
  - `monthEndProjection(12_000, 10, 30) == 36_000`;
  - `monthEndProjection(12_000, 4, 30) == null`;
  - `monthEndProjection(10_050, 5, 31) == 62_300` (62 310 arredondado a 62 300);
  - `perDayLeft(20_000, 18_530, 10) == 147`;
  - `perDayLeft(20_000, 20_000, 10) == null`;
  - `perDayLeft(20_000, 1_000, 0) == null`;
  - `categoryDailyCumulative` ignora as outras categorias e acumula por dia;
  - `merchantMonthly` devolve 6 entradas com 0 nos meses sem gasto;
  - `topMerchantsIn` ignora as lojas de outras categorias.
- [ ] **Step 2:** Correr `./gradlew :core:test` e confirmar que falham.
- [ ] **Step 3:** Implementar, reutilizando `inMonth`, `spendCents`, `counterpartKey`,
  `divideHalfUp` e `MonthTotal` de `categoryHistory`.
- [ ] **Step 4:** Correr `:core:test` e confirmar que passam.
- [ ] **Step 5:** Commit `feat(core): projeção, ritmo por categoria e histórico por loja`.

### Task 2: Navegação

**Files:**
- Modify: `ui/navigation/WalIntelRoot.kt`, `ui/analysis/AnalysisScreen.kt` (tirar o ícone das
  Definições e `openSettings` de `AnalysisNavigation`), `ui/transactions/TransactionsScreen.kt`
  (cabeçalho com `IconButton` «Importar extrato», ícone `upload_file`, em vez do botão
  «+ Importar»)
- Delete: `ui/components/WalIntelNavBar.kt`. `NavItem` passa para `WalIntelRoot.kt`, privado.
- Test: os testes atuais de navegação e de raiz (`WalIntelRootTest` ou equivalentes),
  `TransactionsScreenshotTest`, `AnalysisScreenshotTest`, `HomeScreenshotTest`

**Interfaces:**
- `bottomBar` passa a ter uma `NavigationBar` com 3 `NavigationBarItem`. Cada um tem ícone
  `Symbol(icon, filled = selected)` e rótulo sempre visível (`alwaysShowLabel = true`).
- Mantêm-se `selectTab`, a visibilidade animada e `lastTab`.
- O `contentPadding` passado aos ecrãs é o do `Scaffold`. Retira-se a margem extra de 16 dp.

- [ ] **Step 1: Teste a falhar**
  - Com o separador Movimentos ativo, existe um nó com o rótulo «Movimentos» visível e o
    estado selecionado. Os rótulos «Início» e «Análise» também estão visíveis.
  - O ecrã Análise não tem nenhum nó com a descrição «Definições».
- [ ] **Step 2:** Implementar.
- [ ] **Step 3:** Correr o gate.
- [ ] **Step 4:** Regravar as capturas dos três separadores.
- [ ] **Step 5:** Commit `feat(ui): barra de navegação normal com 3 separadores`.

### Task 3: Componentes novos

**Files:**
- Create: `ui/components/ProgressRing.kt`, `SpotlightCard.kt`, `EntryTile.kt`, `MiniBars.kt`
- Modify: `ui/catalog/DesignCatalog.kt`, `ui/theme/Color.kt` (as famílias de destaque: `Amber`,
  `Green`, `Cyan`, `Violet`, cada uma com fundo e texto em claro e em escuro)
- Test: `DesignCatalogScreenshotTest` (regravar), mais um `ComponentsTest` com as semânticas

**Interfaces:**
- `@Composable fun ProgressRing(fraction: Float, tone: RingTone, size: Dp, modifier: Modifier = Modifier, center: @Composable () -> Unit = {})`,
  com `enum class RingTone { NEUTRAL, OK, WARNING, OVER }`.
- `fun ringTone(percent: Int, hasBudget: Boolean): RingTone` devolve:
  - NEUTRAL sem orçamento;
  - OVER acima de 100;
  - WARNING a partir de `RING_WARNING_PERCENT = 85`;
  - OK no resto.
- `@Composable fun SpotlightCard(family: SpotlightFamily, eyebrow: String, title: String, detail: String?, onClick: (() -> Unit)?, modifier: Modifier = Modifier)`.
- `@Composable fun EntryTile(icon: String, title: String, summary: String, onClick: () -> Unit, modifier: Modifier = Modifier)`.
- `@Composable fun MiniBars(values: List<Long>, labels: List<String>, highlightLast: Boolean, description: String, modifier: Modifier = Modifier)`.

- [ ] **Step 1: Teste a falhar**
  - `ringTone(84, true) == OK`;
  - `ringTone(85, true) == WARNING`;
  - `ringTone(101, true) == OVER`;
  - `ringTone(120, false) == NEUTRAL`;
  - um `MiniBars` com `description = "x"` expõe essa descrição;
  - um `EntryTile` é um botão com o título e o resumo no texto.
- [ ] **Step 2:** Implementar.
- [ ] **Step 3:** Juntar ao catálogo e regravar as capturas do catálogo.
- [ ] **Step 4:** Correr o gate.
- [ ] **Step 5:** Commit `feat(ui): anel, cartão de destaque, entrada e barras pequenas`.

### Task 4: Início

**Files:**
- Modify: `ui/home/HomeScreen.kt`, `HomeViewModel.kt`, `CategoryBars.kt`, `WalIntelRoot.kt`
  (`HomeNavigation` ganha `openImport`, `openSettle`, `openTransaction`)
- Test: `HomeViewModelTest`, `HomeScreenTest`, `HomeScreenshotTest` (regravar todas as `home_*`)

**Interfaces:**
- Consumes: os componentes da Task 3 e `toLinkFilter(month)`.
- `MonthPage` ganha:
  - `toLinkCount: Int`;
  - `people: List<Pair<String, Long>>` (nome, saldo; ≠ 0; os maiores em valor absoluto
    primeiro; até 2);
  - `recent: List<TransactionWithCategory>` (os 3 últimos do mês);
  - `ring: List<CategoryRing>`, com
    `data class CategoryRing(val categoryId: Long, val spentCents: Long, val fraction: Float, val tone: RingTone)`
    e até 4 categorias de despesa com mais gasto.
- `HomeUiState` ganha `lastImportDate: LocalDate?`.
- `HomeNavigation`:
  - `openImport: () -> Unit` abre o seletor, como o botão dos Movimentos;
  - `openSettle: (YearMonth) -> Unit` abre a página Acertos (Task 7; até lá abre a Análise);
  - `openTransaction: (Long) -> Unit` abre os Movimentos do mês com o detalhe desse movimento
    aberto. Se abrir o detalhe por id não for simples, abre os Movimentos com `focusDay` nesse
    dia (fica registado como decisão no ledger).

Ordem do conteúdo de um mês: saldos → cartão do mês → Para rever → destaques → categorias →
recentes. O detalhe de cada bloco está no design, secção «Início».

- [ ] **Step 1: Testes a falhar**
  - **ViewModel:**
    - um mês com 2 créditos por ligar dá `toLinkCount == 2`;
    - com 5 categorias de despesa, `ring` tem as 4 maiores;
    - uma categoria com orçamento 100 € e 90 € gastos dá `WARNING` e fração 0,9;
    - sem orçamento, a fração é a parte do total;
    - `people` exclui saldos 0.
  - **Ecrã:**
    - com 0 por classificar e 0 por ligar, aparece «Tudo revisto · último extrato a 30 nov» e
      «Importar extrato»;
    - com 3 por classificar, tocar na linha chama `openTransactions` com
      `uncategorizedOnly = true`;
    - «Ver todas (5)» expande a lista de barras.
- [ ] **Step 2:** Implementar. Retirar os mosaicos e o `UncategorizedChip`. `Budgets` passa a
  ser servido pelos anéis.
- [ ] **Step 3:** Correr o gate.
- [ ] **Step 4:** Regravar as `home_*`, incluindo claro e muitas categorias, e rever cada uma.
- [ ] **Step 5:** Commit `feat(ui): novo Início`.

### Task 5: Movimentos

**Files:**
- Modify: `ui/transactions/TransactionsScreen.kt`, `TransactionRow.kt`, `Grouping.kt`
- Test: `TransactionsScreenshotTest` (regravar as `transactions_*`), `TransactionRowTest`

**Interfaces:** Sem mudanças de API. A seleção múltipla, os filtros e o `focusDay` continuam
iguais.

- [ ] **Step 1: Teste a falhar**
  - uma linha por classificar tem o texto «Por classificar»;
  - uma linha da conta cartão refeição tem o texto «Cartão refeição».
- [ ] **Step 2:** Implementar:
  - os grupos do dia dentro de um cartão (`surfaceContainer`, cantos de 22 dp);
  - o cabeçalho do dia fora do cartão;
  - o avatar tracejado e o texto na cor de aviso nos por classificar;
  - a etiqueta da conta.
- [ ] **Step 3:** Correr o gate.
- [ ] **Step 4:** Regravar as capturas.
- [ ] **Step 5:** Commit `feat(ui): Movimentos agrupados em cartões`.

### Task 6: Detalhe do movimento

**Files:**
- Modify: `ui/transactions/TransactionDetailSheet.kt`, `DetailViewModel.kt`
- Test: `DetailViewModelTest`, `TransactionDetailSheetTest`, as capturas `transaction_detail_*`,
  `refund_*` e `person_detail_*`

**Interfaces:**
- Consumes: `merchantMonthly` (Task 1), `MiniBars` (Task 3).
- `DetailUiState` ganha:
  - `rule: RuleEntity?`: a regra que corresponde ao movimento, encontrada com a mesma
    correspondência que a importação usa. Null se a categoria foi escolhida à mão ou se nenhuma
    regra corresponde;
  - `merchantHistory: List<MonthTotal>?`: null quando há menos de 2 meses com gasto;
  - `merchantThisMonth: Pair<Int, Long>?` (vezes, total).
- `TransactionDetailSheet` ganha `onOpenRule: (Long) -> Unit` e `onSeeMerchant: (String) -> Unit`.
  - «Editar» da regra abre as Regras com o editor dessa regra aberto. Se isso exigir uma rota
    nova, `RulesRoute(editRuleId: Long? = null)`.
  - «Ver todos nesta loja» abre os Movimentos com `TransactionFilter(text = nome da loja)`.

- [ ] **Step 1: Testes a falhar**
  - **ViewModel:**
    - um movimento categorizado por uma regra de texto «MERCEARIA» tem `rule` com esse texto;
    - um movimento com `categoryManual = true` tem `rule == null`;
    - uma loja com gasto em 3 meses tem `merchantHistory` com 6 entradas;
    - com gasto em 1 só mês, `merchantHistory == null`.
  - **Ecrã:**
    - «Mais detalhes» está fechado e, ao tocar, mostra «Referência»;
    - uma entrada mostra «Ligar a uma despesa» e uma saída não mostra;
    - uma despesa dividida mostra «A tua parte» e as ações atuais de desligar e limpar.
- [ ] **Step 2:** Implementar pela ordem do design:
  1. cabeçalho;
  2. cartão essencial;
  3. regra;
  4. nesta loja;
  5. divisão e reembolso (cronologia);
  6. ações;
  7. nota.

  Mantêm-se todas as perguntas e diálogos atuais.
- [ ] **Step 3:** Correr o gate.
- [ ] **Step 4:** Regravar as capturas.
- [ ] **Step 5:** Commit `feat(ui): novo detalhe do movimento`.

### Task 7: Análise — vista geral e páginas

**Files:**
- Modify:
  - `ui/navigation/Routes.kt`: `@Serializable data class AnalysisPageRoute(val page: AnalysisPage, @Serializable(with = YearMonthSerializer::class) val month: YearMonth) : NavKey`,
    com `enum class AnalysisPage { TIPS, SPENDING, FIXED, SETTLE, BALANCE }`;
  - `WalIntelRoot.kt`: a entrada nova e `AnalysisNavigation.openPage`; `HomeNavigation.openSettle`
    passa a abrir `AnalysisPageRoute(SETTLE, month)`;
  - `ui/analysis/AnalysisScreen.kt`.
- Create: `ui/analysis/AnalysisPageScreen.kt`, que usa o `AnalysisViewModel` atual para o mês da
  rota.
- Test: `AnalysisScreenTest`, `AnalysisScreenshotTest` (regravar as `analysis_*`), um teste de
  navegação.

**Interfaces:**
- Na vista geral:
  - resumo e `MonthsSection`;
  - destaque (a primeira dica, num `SpotlightCard`) com «Ver todas (N)», que abre TIPS;
  - a grelha de `EntryTile`;
  - `RecapLink` e o cartão de permissão.
- Páginas:
  - **TIPS:** `TipsSection` com todas as dicas;
  - **SPENDING:** `MerchantsSection`, `SmallSpendsSection`, `WeekdaySection`;
  - **FIXED:** `RecurringSection`;
  - **SETTLE:** `SettleSection`, `RefundsSection`;
  - **BALANCE:** `BalanceSection`, `BettingSection`.
- Cada página mostra as mesmas condições de visibilidade que tem hoje. Uma página sem nada
  mostra «Sem dados neste mês».
- Resumos das entradas:
  - **Gastos:** a categoria com mais gasto e o valor;
  - **Fixos:** a soma mensal dos ativos e quantos são;
  - **Acertos:** a frase do maior saldo, ou «Tudo acertado»;
  - **Saldo:** o saldo da conta à ordem no último dia do mês.

- [ ] **Step 1: Testes a falhar**
  - tocar em «Fixos» empilha `AnalysisPageRoute(FIXED, month)`;
  - voltar regressa a `AnalysisRoute` com o mesmo `sharedMonth`;
  - escolher o separador Movimentos a partir de uma página deixa o back stack
    `[HomeRoute, TransactionsRoute()]`;
  - uma página FIXED de um mês sem fixos mostra «Sem dados neste mês».
- [ ] **Step 2:** Implementar.
- [ ] **Step 3:** Correr o gate.
- [ ] **Step 4:** Regravar as capturas, com uma captura por página.
- [ ] **Step 5:** Commit `feat(ui): Análise com vista geral e páginas`.

### Task 8: Categoria

**Files:**
- Modify: `ui/categories/CategoryDetailScreen.kt`, `CategoryDetailViewModel.kt`,
  `ui/charts/PaceChart.kt` (parâmetros opcionais `reference: Long?` e `projection: Long?`, que
  desenham uma linha horizontal tracejada e uma linha tracejada do último dia até ao fim)
- Test: `CategoryDetailViewModelTest`, `CategoryDetailScreenTest`, as capturas
  `category_detail_*`

**Interfaces:**
- Consumes: `categoryDailyCumulative`, `monthEndProjection`, `perDayLeft`, `topMerchantsIn`
  (Task 1), `ProgressRing` e `ringTone` (Task 3).
- `CategoryDetailUiState` ganha:
  - `daily: List<Long>`;
  - `previousDaily: List<Long>?`;
  - `day: Int` (o último dia com dados no mês, ou o mês inteiro se for passado);
  - `projectionCents: Long?`;
  - `perDayLeftCents: Long?`;
  - `merchants: List<MerchantTotal>`.
- Deixa de usar `history` no ecrã. O ViewModel pode continuar a calculá-lo para a média.

- [ ] **Step 1: Testes a falhar**
  - **Mês corrente:**
    - dia 10, 120 € gastos, mês de 30 dias, orçamento 200 €: `projectionCents == 36_000` e
      `perDayLeftCents == 400`;
    - dia 3: `projectionCents == null`.
  - **Mês passado:** `projectionCents == null` e `perDayLeftCents == null`.
  - **Categoria de rendimento:** sem anel e sem projeção, sem exceções.
  - **Ecrã:**
    - com projeção mostra «Vais acabar em ~360 €»;
    - acima do orçamento mostra «Passaste …».
- [ ] **Step 2:** Implementar:
  - hero com anel, ou valor e média;
  - ritmo;
  - onde mais gastas;
  - movimentos;
  - «Orçamento» no cabeçalho.
- [ ] **Step 3:** Correr o gate.
- [ ] **Step 4:** Regravar as capturas.
- [ ] **Step 5:** Commit `feat(ui): Categoria com ritmo e projeção`.

### Task 9: Versão e revisão final

**Files:**
- Modify: `app/build.gradle.kts` (0.5.0 / 7), `README.md` (a secção dos ecrãs, se descrever a
  navegação antiga)

- [ ] **Step 1:** Versão.
- [ ] **Step 2:** Correr o gate e `:app:packageRelease`.
- [ ] **Step 3:** Confirmar que nenhuma captura órfã ficou no repositório (capturas de ecrãs
  retirados: mosaicos, chip).
- [ ] **Step 4:** Commit `chore: 0.5.0`.
- [ ] **Step 5:** Atualizar o ledger.

## Estado

- Design aprovado na conversa a 2026-12-05. Execução com subagentes, aprovada pelo utilizador.
- Branch `plano-5-redesenho` (a partir de `plano-4-bloqueio`), no worktree
  `.claude/worktrees/plano-3-contas`. Ledger: `.superpowers/sdd/2026-12-05-walintel-plano-5-redesenho/progress.md`.
- Tarefas 1–9 feitas e revistas, uma a uma (commits 40306de..80f6a48). A revisão final do
  branch pediu correções, feitas em 62be202.
- Decisões tomadas durante a execução, a confirmar pelo utilizador:
  - «Média de 6 meses» passou a «Média» (é a mesma média de até 3 meses comparáveis que o
    Início usa);
  - «Falta receber» na compra de uma pessoa passou a «Parte de <Pessoa>»;
  - a projeção do fim do mês aparece também em categorias sem orçamento (como no design);
  - «por classificar» no «Para rever» continua global (o filtro atual);
  - «Nesta loja» conta até ao mês do último movimento, não até ao mês do relógio.
- Publicada a 2026-12-05 com autorização do utilizador: commit único bb31307 em main e release
  v0.5.0 com `WalIntel-0.5.0.apk` (12 455 913 bytes, certificado verificado).
- Próximo passo (pela ordem combinada): brainstorming e plano da Wishlist; depois Investimentos.
