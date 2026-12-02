# WalIntel — plano 2: estatísticas e dicas (0.2.0)

> **Para agentes:** SUB-SKILL OBRIGATÓRIA: superpowers:subagent-driven-development, tarefa a
> tarefa. Passos com `- [ ]`. No fim de cada tarefa: commit e ledger
> (`.superpowers/sdd/2026-12-02-walintel-plano-2-estatisticas/progress.md`).

**Objetivo:** responder a «onde posso gastar menos e onde posso gastar melhor».
- Início completo: ritmo do mês, média nas barras, orçamentos e uma dica.
- Um separador **Análise** com as métricas da fase 2.
- O detalhe de cada categoria.
- Reembolsos, pagamentos fixos e orçamentos.
- As dicas A–E e G–I.
- A notificação do resumo do mês.

A dica F (wishlist) fica para a fase 3.

**Arquitetura:** a mesma do plano 1.
- **`:core`:** toda a matemática, no pacote novo `pt.walintel.core.analysis` (séries, fixos,
  reembolsos, resumo) e em `pt.walintel.core.tips` (dicas).
- **`:app`:**
  - um `AnalysisRepository` junta, fora da main thread, os movimentos, as categorias, os
    orçamentos, as ligações, os estados dos fixos e as dicas dispensadas, e entrega
    `Flow<MonthAnalysis>`;
  - os ecrãs são `XxxScreen` sem estado com `@HiltViewModel`;
  - a base de dados passa à **versão 2** com uma migração automática testada.

**Design:** `docs/2026-12-02-walintel-design.md`, secções «Métricas (fase 2)», «Dicas (fase 2)»,
«Modelo de dados» e «Chamadas minhas».

**Ponto de partida:** o branch `main` (0.1.1, commit `3dfc59b`). O código e as convenções são os
do plano 1 (`docs/2026-12-02-walintel-plano-1-base.md`).

## Restrições globais

- Valem todas as do plano 1: JDK do Android Studio; versões no catálogo; Kotlin em inglês e
  textos pt-PT (tu) em `strings.xml` com plurais; dinheiro em `Long` cêntimos; `:core` sem
  Android; ecrãs sem estado com ViewModel e `StateFlow`; molas do `motionScheme`; cada ecrã aplica
  o `contentPadding` dentro do scroll; capturas Roborazzi abertas e vistas; testes com BD fecham o
  `ViewModelStore` e o app scope antes da BD; dados de teste sintéticos; nada de `amostras_reais/`
  no repositório.
- **Dependências novas deste plano** (e mais nenhuma): `androidx.work:work-runtime-ktx`,
  `androidx.hilt:hilt-work` e `androidx.hilt:hilt-compiler` (KSP), na versão estável mais
  recente, confirmada na T12.
- **Gastar** quer dizer sempre o mesmo que no resumo do mês. Uma única função do `:core` define-o
  para os movimentos:
  - numa categoria de **despesa** conta `−amountCents` (as devoluções abatem);
  - **sem categoria** contam só os débitos, por `−amountCents`;
  - as categorias de **entrada** e **neutras** ficam de fora.
- Os gráficos são desenhados em `Canvas` (nada de bibliotecas de gráficos). Têm semântica para o
  leitor de ecrã (uma descrição com os números) e animam com molas do `motionScheme`.
- A app instalada tem dados reais: **a atualização de 0.1.x para 0.2.0 não pode perder nada.**
- **Versão no fim:** `versionName "0.2.0"`, `versionCode 3`. Publicar no GitHub só depois de o
  utilizador confirmar.
- **No fim de cada tarefa:** `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug` sem
  erros, depois commit e ledger.

## Pontos de atenção

1. **Atualizar de 0.1 para 0.2** mantém todos os movimentos, as categorias, as regras e as
   importações. A migração 1→2 é testada a partir do `app/schemas/.../1.json` real, com dados lá
   dentro. (T5)
2. **Pouco histórico** (o primeiro mês importado, meses sem dados pelo meio) → sem traço de média,
   sem comparação de ritmo e sem dicas que dependam de médias. Nunca aparece «0%» nem «infinito».
   (T2, T4, T8)
3. **Reembolsos:**
   - ligar um crédito a uma despesa só mexe nesse crédito;
   - desligar devolve-o a «por classificar» e às regras;
   - reimportar não parte as ligações;
   - apagar uma categoria não deixa ligações penduradas.
   (T5, T11)
4. **As dicas não chateiam:** uma dica dispensada não volta para o mesmo mês, o Início mostra no
   máximo uma, e a chave de cada dica é estável entre cálculos. (T4, T8)
5. **Notificação do resumo:** sem autorização, desligada ou sem dados → nada rebenta e não chega
   mais do que uma notificação por mês. (T12)

---

### Tarefa 1: Arrumar os pendentes da 0.1

**Ficheiros:**
- `categorizing/RuleLearner.kt`, `data/TransactionRepository.kt`, `data/db/Daos.kt`,
  `ui/transactions/{TransactionsViewModel.kt,TransactionRow.kt,SelectionBar.kt}`;
- `ui/home/HomeScreen.kt`;
- `.github/workflows/check.yml`;
- os testes de cada um.

**O que muda:**
- **Escrita em lote** (`categorizeMany` e `undo`): lê os movimentos com `getMany` em blocos de
  500 e escreve com `UPDATE transactions SET categoryId = :c, categoryManual = 1 WHERE id IN (:ids)`,
  também em blocos de 500. O desfazer agrupa os movimentos por `(categoryId, manual)` anteriores e
  faz um `UPDATE … IN` por grupo. Teste: 1200 movimentos selecionados → categorizar e desfazer
  certos.
- **KDoc** de `setCategory` de volta ao sítio certo.
- **`pickForSelection`:** no caminho sem pergunta, só categoriza se a seleção ainda for a mesma.
- **`TransactionRow`:** em seleção usa só o `toggleableState`, sem o `selected`.
- **«Selecionar tudo»:** passa a ter um `TooltipBox`.
- **Pager do Início:** a guarda `awaiting` limpa-se quando o mês do ViewModel é diferente do
  pedido e o pager não está a deslizar.
- **Fade de 12 dp** no topo da zona que desliza por baixo do saldo e do chip fixos.
- **CI:** `actions/setup-java@v5` e as versões atuais de `actions/checkout` e
  `gradle/actions/setup-gradle`, sem avisos de Node 20.

- [ ] **Passo 1:** testes que falham (o lote de 1200; a seleção que muda a meio).
- [ ] **Passo 2:** implementar. A suite e o lint passam.
- [ ] **Passo 3:** commit `chore: arrumar pendentes da 0.1`.

### Tarefa 2: Séries e médias (`:core`)

**Ficheiros:** criar `core/src/main/kotlin/pt/walintel/core/analysis/{Movement.kt,Series.kt}`;
testes em `core/src/test/.../analysis/SeriesTest.kt`.

**Interfaces (produz):**
- `data class Movement(val id: Long, val date: LocalDate, val orderInDay: Int, val amountCents: Long, val balanceAfterCents: Long, val categoryId: Long?, val categoryType: CategoryType?, val isBetting: Boolean, val kind: TransactionKind, val merchant: String, val counterparty: String?)`
- `fun Movement.spendCents(): Long`: a definição de «gastar» das restrições globais.
- `fun Movement.counterpartKey(): String`: `"C:" + normalize(counterparty)` nas transferências
  com contraparte; senão `"M:" + merchant`.
- `fun dailyCumulativeSpend(ms: List<Movement>, month: YearMonth): List<Long>`: o tamanho é
  `month.lengthOfMonth()` e o índice 0 é o dia 1.
- `data class Pace(val day: Int, val spentCents: Long, val previousCents: Long?, val changePercent: Int?)`
  e `fun pace(ms: List<Movement>, month: YearMonth): Pace?`:
  - `day` é o dia do último movimento do mês; sem movimentos no mês → `null`;
  - `previousCents` é o acumulado do mês anterior até `min(day, comprimento dele)`, ou `null`
    se o mês anterior não tem movimentos;
  - `changePercent = round((spent − previous) × 100 / previous)`, e é `null` se
    `previous ≤ 0`.
- `fun categoryAverages(ms: List<Movement>, month: YearMonth): Map<Long, Long>`:
  - por categoria de despesa, a média dos totais (as mesmas regras do `summarizeMonth`) nos até
    3 meses **anteriores** a `month` que tenham movimentos, do mais recente para trás, saltando
    os meses sem nenhum;
  - arredonda ao cêntimo (HALF_UP);
  - sem nenhum mês anterior com dados → mapa vazio.
- `data class MonthFlow(val month: YearMonth, val inCents: Long, val outCents: Long)` e
  `fun monthlyHistory(ms: List<Movement>, endMonth: YearMonth, count: Int = 6): List<MonthFlow>`:
  do mais antigo ao mais recente, incluindo os meses vazios a zero.
- `fun endOfDayBalances(ms: List<Movement>, from: LocalDate, to: LocalDate): List<Pair<LocalDate, Long>>`:
  - o saldo após do último movimento de cada dia, ordenado por `(date, orderInDay, id)`;
  - os dias sem movimentos repetem o saldo anterior;
  - os dias antes do primeiro movimento não aparecem.
- `fun dailySpend(ms: List<Movement>, month: YearMonth): Map<LocalDate, Long>` (para o
  calendário).
- `data class WeekdayPattern(val averages: Map<DayOfWeek, Long>, val peak: DayOfWeek?, val ratio: Double?)`
  e `fun weekdayPattern(ms: List<Movement>, lastDay: LocalDate, factor: Double = 1.8): WeekdayPattern?`:
  - a janela são os 91 dias que acabam em `lastDay`;
  - `null` se o primeiro movimento for depois de `lastDay − 27 dias`;
  - a média de cada dia da semana é o gasto total desse dia da semana na janela a dividir pelo
    número de vezes que ele aparece na janela;
  - `peak` é o dia cuja média é ≥ `factor` × a média dos outros 6, senão `null`;
  - `ratio` é essa razão, arredondada a uma casa.

- [ ] **Passo 1: testes que falham.**
  - **`spendCents`:**
    - despesa −1000 → 1000;
    - despesa +200 → −200;
    - sem categoria −500 → 500;
    - sem categoria +300 → 0;
    - entrada e neutra → 0.
  - **`pace`:** em Nov 2026, dia 1 Supermercado −1000, dia 3 sem categoria −500, dia 3
    Supermercado +200, dia 10 −3000; em Out 2026, dia 2 −2000, dia 3 −1000, dia 20 −5000.
    - Com os movimentos de novembro até ao dia 3 → `Pace(3, 1300, 3000, −57)`.
    - Com todos → `Pace(10, 4300, 3000, 43)`.
    - Um mês anterior vazio → `previousCents null` e `changePercent null`.
  - **`categoryAverages`** para dezembro, com a categoria 1 a ter Nov 30000, Out 10000,
    Set sem movimentos e Ago 20000 → `{1: 20000}`. Só com Nov → `{1: 30000}`. Sem nada antes →
    `{}`.
  - **`monthlyHistory`** com dados só em Set e Nov → 6 entradas (Jun–Nov), com Jun, Jul, Ago e
    Out a zero.
  - **`endOfDayBalances`:** num dia com dois movimentos (saldos 1000 e 950, `orderInDay` 0 e 1)
    dá 950; o dia seguinte sem movimentos também dá 950.
  - **`weekdayPattern`:** 91 dias com −4000 a cada sábado e −1000 nos outros dias →
    `peak SATURDAY` e `ratio 4.0`. Com −1000 todos os dias → `peak null`. Só com 20 dias de
    dados → `null`.
- [ ] **Passo 2:** implementar → PASSA.
- [ ] **Passo 3:** commit `feat(core): séries, ritmo e médias para a análise`.

### Tarefa 3: Comerciantes, pequenos gastos, fixos, apostas, reembolsos e resumo (`:core`)

**Ficheiros:** criar `core/src/main/kotlin/pt/walintel/core/analysis/{Merchants.kt,Recurring.kt,Betting.kt,Refunds.kt,Recap.kt}`
e os testes correspondentes.

**Interfaces (produz):**
- `data class MerchantTotal(val key: String, val totalCents: Long, val visits: Int, val averageCents: Long)`
  e `fun topMerchants(ms: List<Movement>, month: YearMonth, n: Int = 5): List<MerchantTotal>`:
  - agrupa por `counterpartKey`;
  - `totalCents` é a soma do `spendCents` do grupo;
  - `visits` são os movimentos com `spendCents > 0`;
  - `averageCents = total / visits`, em HALF_UP;
  - só entram os grupos com total > 0, ordenados pelo total desc.
- `data class SmallSpends(val count: Int, val totalCents: Long, val annualProjectionCents: Long?)`
  e `fun smallSpends(ms: List<Movement>, month: YearMonth, limitCents: Long = 500): SmallSpends`:
  - contam as compras (`PURCHASE`) com `amountCents < 0` e `|amountCents| ≤ limitCents`;
  - a projeção é a média dos totais pequenos dos até 3 meses anteriores com dados × 12, ou
    `null` se não houver nenhum.
- `enum class RecurringState { CANDIDATE, CONFIRMED, IGNORED }`,
  `data class Recurring(val key: String, val monthlyCents: Long, val annualCents: Long, val lastCents: Long, val previousCents: Long?, val risePercent: Int?, val months: Int)`
  e `fun detectRecurring(ms: List<Movement>, asOf: YearMonth): List<Recurring>`:
  - **janela:** os 6 meses que acabam em `asOf`;
  - **quem conta:** os débitos (`amountCents < 0`) com `spendCents > 0`, agrupados por
    `counterpartKey`;
  - **condições para entrar:** no máximo um débito por mês, todos os valores absolutos a ±15% da
    mediana, e ≥ 3 meses distintos. Um débito direto basta-lhe ≥ 2 meses **seguidos**;
  - **custos:** `monthlyCents` = a mediana (a média dos dois do meio, HALF_UP),
    `annualCents = monthly × 12`;
  - **subida:** `risePercent = round((last − previous) × 100 / previous)`, mas só quando dá ≥ 3,
    senão `null`;
  - **ordem:** pelo `annualCents` desc.
- `data class BettingBalance(val depositedCents: Long, val withdrawnCents: Long) { val netCents: Long }`,
  e `fun bettingBalance(ms: List<Movement>, month: YearMonth?): BettingBalance`:
  - conta só as categorias de apostas;
  - `month == null` dá o total desde sempre;
  - `net = withdrawn − deposited`.
- `fun refundCandidates(credit: Movement, ms: List<Movement>, days: Long = 30, limit: Int = 20): List<Movement>`:
  - são os débitos de categorias de despesa ou sem categoria, com data em
    `[credit.date − days, credit.date]`;
  - ordenados por `|dias de distância|` asc, depois `|valor|` desc.
- `fun yourShareCents(expense: Movement, linkedCredits: List<Movement>): Long` =
  `−expense.amountCents − Σ credits.amountCents`.
- `data class Recap(val month: YearMonth, val inCents: Long, val outCents: Long, val savedCents: Long, val biggestRise: Pair<Long, Int>?, val topCategory: Long?, val needsImport: Boolean)`
  e `fun monthRecap(ms: List<Movement>, month: YearMonth, lastMovementDate: LocalDate?): Recap`:
  - `biggestRise` é a categoria de despesa com a maior subida percentual em relação ao mês
    anterior, entre as que tinham ≥ 1000 cêntimos no mês anterior;
  - `topCategory` é a de maior total;
  - `needsImport = lastMovementDate == null || lastMovementDate < month.atEndOfMonth() − 1 dia`.

- [ ] **Passo 1: testes que falham.**
  - **`topMerchants`** em novembro: PINGO DOCE −1000, −2000 e −300; UBER TRIP −720; IPS a sair
    para «Fulano» −5000; DEV ZARA +3450 (devolução, mas sem categoria e a crédito, por isso não
    conta); ordenado (entrada). Dá:
    - `[C:FULANO 5000/1/5000, M:PINGO DOCE 3300/3/1100, M:UBER TRIP 720/1/720]`.
  - **`smallSpends`** com as compras −300, −450, −500, −501 e −120 → `count 4` e
    `total 1370`. Com totais pequenos nos 3 meses anteriores de 1000, 2000 e 3000 →
    `projeção 24000`.
  - **`detectRecurring`** com `asOf` = Nov 2026 (janela Jun–Nov). Entram:
    - `M:SPOTIFY` de Jun a Nov a −799 → `monthly 799`, `annual 9588`, `months 6`, sem subida;
    - `M:GINASIO` Set −3000, Out −3000, Nov −3090 → entra, com `risePercent 3`;
    - `M:CA` (débito direto) Out −2450 e Nov −2450 → entra.

    Ficam de fora:
    - `M:CONTINENTE`, com dois em outubro;
    - `M:ZARA` Set −5000, Out −2000, Nov −5000, porque o 2000 sai dos ±15%;
    - `M:NETFLIX` (compra), só em Out e Nov.
  - **`bettingBalance`** em novembro com −2000, −1000 e +1500 → `3000/1500/−1500`. Desde
    sempre, com mais −500 em outubro → `net −2000`.
  - **`refundCandidates`** para um crédito de +6000 a 20 Nov, com os débitos de 18 Nov −8000,
    21 Nov −500, 25 Out −2000 e 15 Out −3000 → `[18 Nov, 25 Out]`.
  - **`yourShareCents`** com −8000 e +6000 → 2000.
  - **`monthRecap`** de novembro: com Refeições a Out 20000 e Nov 27600 → `biggestRise` a +38%;
    com `lastMovementDate` a 28 Nov → `needsImport true`; a 29 Nov → `false`.
- [ ] **Passo 2:** implementar → PASSA.
- [ ] **Passo 3:** commit `feat(core): comerciantes, fixos, apostas, reembolsos e resumo do mês`.

### Tarefa 4: Motor de dicas (`:core`)

**Ficheiros:** criar `core/src/main/kotlin/pt/walintel/core/tips/Tips.kt`; testes em
`core/src/test/.../tips/TipsTest.kt`.

**Interfaces (produz):**
- `data class TipThresholds(val smallSpendCents: Long = 500, val paceMinAverageCents: Long = 2000, val weekdayFactor: Double = 1.8)`
- `enum class PaceBasis { PREVIOUS_MONTH, AVERAGE }`, `enum class BudgetLevel { WARN_80, OVER_100 }`
- `sealed interface Tip { val key: String; val priority: Int }`, com estes tipos:
  - `BudgetWarning(categoryId, spentCents, limitCents, level)`: prioridade 100 (OVER_100) ou 70
    (WARN_80);
  - `Pace(categoryId, spentCents, compareCents, basis, daysLeft)`: 90;
  - `RecurringRise(recurringKey, previousCents, lastCents, percent)`: 60;
  - `Weekday(day, ratio)`: 50;
  - `SmallSpendsTip(totalCents, annualProjectionCents)`: 40;
  - `Betting(monthNetCents, allTimeNetCents)`: 30;
  - `RecurringSummary(count, annualCents)`: 20.
- **Chaves:**
  - `budget:<cat>:<aaaa-mm>:<80|100>`
  - `pace:<cat>:<aaaa-mm>`
  - `rise:<key>:<aaaa-mm>`
  - `weekday:<DAY>:<aaaa-mm>`
  - `small:<aaaa-mm>`
  - `betting:<aaaa-mm>`
  - `recurring:<count>`
- `data class TipInput(val month: YearMonth, val movements: List<Movement>, val budgets: Map<Long, Long>, val recurringStates: Map<String, RecurringState>, val thresholds: TipThresholds, val dismissed: Set<String>)`
  e `fun computeTips(input: TipInput): List<Tip>`:
  - ordenadas por prioridade desc e depois pela chave;
  - as dispensadas ficam de fora;
  - os fixos `IGNORED` não entram em nenhuma dica.
- **A. Ritmo:**
  - só no mês do último movimento de todos, `D` = o dia dele;
  - para cada categoria de despesa com média (T2) ≥ `paceMinAverageCents`, gasto até `D` =
    `G`;
  - se o mês anterior tem total > 0 e `G` > esse total → `basis PREVIOUS_MONTH`;
  - senão, se `G` > a média → `basis AVERAGE`;
  - `daysLeft = comprimento do mês − D`.
- **D. Orçamento:** gasto do mês / limite ≥ 100% → `OVER_100`; ≥ 80% → `WARN_80`.
- **B. Fixos:** um `RecurringRise` por fixo não ignorado com subida; e um
  `RecurringSummary(count, Σ annual)` dos fixos `CONFIRMED`, só se houver algum.
- **C. Pequenos gastos:** só se `count ≥ 5` e houver projeção.
- **H. Dia caro:** a partir do `weekdayPattern` com `lastDay` = último movimento, se houver
  `peak`.
- **I. Apostas:** só se a categoria de apostas tiver movimentos no mês.

- [ ] **Passo 1: testes que falham.**
  - **Ritmo:** Refeições com média de 3 meses ≥ 2000, gasto até 17 Nov de 28500 e total de
    outubro de 24000 → `Pace(cat, 28500, 24000, PREVIOUS_MONTH, 13)` com a chave
    `pace:<cat>:2026-11` (o exemplo do design: 285 €, 240 €, faltam 13 dias).
  - **Ritmo sem histórico:** sem meses anteriores, não há dica de ritmo.
  - **Orçamento:** limite 25000 e gasto 21000 → `WARN_80`; gasto 26000 → `OVER_100`, à frente
    do ritmo.
  - **Dispensadas:** se a chave da de ritmo estiver em `dismissed`, ela desaparece e as outras
    ficam.
  - **Fixos:** com um ignorado, este não aparece no resumo dos fixos nem na subida.
  - **Ordem:** com várias dicas, a ordem é determinística.
- [ ] **Passo 2:** implementar → PASSA.
- [ ] **Passo 3:** commit `feat(core): motor de dicas`.

### Tarefa 5: Base de dados versão 2 e repositórios

**Ficheiros:**
- Modificar `data/db/{Entities.kt,Daos.kt,WalIntelDatabase.kt,Converters.kt}`.
- Criar `data/{BudgetRepository.kt,RefundRepository.kt,RecurringRepository.kt,TipRepository.kt}`.
- Modificar `data/SettingsRepository.kt` e `di/DataModule.kt`.
- `app/schemas/.../2.json` (gerado).
- No `app/build.gradle.kts`: `sourceSets["test"].assets.srcDir("$projectDir/schemas")`.
- Testes em `app/src/test/kotlin/pt/walintel/data/{MigrationTest.kt,AnalysisReposTest.kt}`.

**Interfaces (produz):**
- **Entidades:**
  - `BudgetEntity(categoryId PK → categories CASCADE, limitCents)`
  - `RefundLinkEntity(creditId PK → transactions CASCADE, expenseId → transactions CASCADE, indexado)`
  - `RecurringStateEntity(key PK, state: RecurringState)`
  - `DismissedTipEntity(key PK, dismissedAt: Long)`
- **Base de dados:** `WalIntelDatabase` passa a versão 2 com
  `autoMigrations = [AutoMigration(from = 1, to = 2)]`.
- **Repositórios:**
  - `BudgetRepository`: `observeAll(): Flow<Map<Long, Long>>`, `set(categoryId, limitCents)`,
    `remove(categoryId)`;
  - `RefundRepository`:
    - `observeAll(): Flow<Map<Long, Long>>` (crédito → despesa);
    - `link(creditId, expenseId)`: numa transação, grava a ligação e põe o crédito na categoria
      da despesa como manual;
    - `unlink(creditId)`: numa transação, apaga a ligação, põe o crédito sem categoria e não
      manual, e reaplica as regras pelo `RuleLearner.thenReapply`;
  - `RecurringRepository`: `observeStates(): Flow<Map<String, RecurringState>>` e
    `setState(key, state)`;
  - `TipRepository`: `observeDismissed(): Flow<Set<String>>`, `dismiss(key)` (com o `Clock`) e
    `resetAll()`.
- **`SettingsRepository`:** junta `tipThresholds: Flow<TipThresholds>` com o setter,
  `recapNotifications: Flow<Boolean>` (por omissão `true`) e `lastRecapMonth: Flow<YearMonth?>`.

- [ ] **Passo 1: testes que falham.**
  - **`MigrationTest`** (`MigrationTestHelper`):
    - cria a BD na versão 1 a partir do `1.json`;
    - insere 2 categorias, 1 regra, 1 importação e 3 movimentos (um deles manual);
    - migra para a versão 2 com `runMigrationsAndValidate`;
    - abre com o Room e lê tudo igual, com as tabelas novas vazias.
  - **Repositórios:**
    - `link` põe o crédito na categoria da despesa e manual;
    - `unlink` devolve-o às regras: um crédito IPS volta a «por classificar», ou à categoria de
      uma regra que bata;
    - apagar a despesa apaga a ligação (CASCADE);
    - apagar a categoria de um orçamento apaga o orçamento;
    - `dismiss` e `resetAll`;
    - os limiares gravam e leem.
- [ ] **Passo 2:** implementar → PASSA. Confirmar que o `2.json` foi gerado e commitado.
- [ ] **Passo 3:** commit `feat(dados): versão 2 com orçamentos, reembolsos, fixos e dicas`.

### Tarefa 6: `AnalysisRepository`

**Ficheiros:** criar `app/src/main/kotlin/pt/walintel/analysis/{AnalysisRepository.kt,MonthAnalysis.kt}`;
teste `app/src/test/.../analysis/AnalysisRepositoryTest.kt`.

**Interfaces (produz):**
- `data class MonthAnalysis(...)`, com:
  - `month`, `lastDay: LocalDate?` e `summary: MonthSummary`;
  - `pace: Pace?`, `dailyCumulative: List<Long>` e `previousDailyCumulative: List<Long>?`;
  - `averages: Map<Long, Long>`, `history: List<MonthFlow>` e
    `balances: List<Pair<LocalDate, Long>>` (os 6 meses);
  - `merchants: List<MerchantTotal>`, `small: SmallSpends`, `weekday: WeekdayPattern?` e
    `dailySpend: Map<LocalDate, Long>`;
  - `recurring: List<Pair<Recurring, RecurringState>>`;
  - `refunds: RefundsSummary(receivedCents, toLinkCount)`;
  - `betting: BettingBalance?` (o mês) e `bettingAllTime: BettingBalance?`;
  - `budgets: List<BudgetProgress(categoryId, spentCents, limitCents)>`;
  - `tips: List<Tip>` e `categories: Map<Long, CategoryEntity>`.
- `class AnalysisRepository @Inject constructor(...)`, com:
  - `fun observe(month: YearMonth): Flow<MonthAnalysis>`:
    - combina os movimentos, as categorias, os orçamentos, as ligações, os estados dos fixos, as
      dicas dispensadas e os limiares;
    - converte cada `TransactionEntity` em `Movement`;
    - calcula tudo no `@DefaultDispatcher`, com `distinctUntilChanged`;
  - `fun observeLatestMonth(): Flow<YearMonth?>`.
- **Recebido de pessoas:** `receivedCents` = a soma dos créditos ligados com data no mês;
  `toLinkCount` = os `TRANSFER_IN` sem categoria do mês.
- As dicas só se calculam para o mês do último movimento; nos outros meses, a lista é vazia.

- [ ] **Passo 1: teste que falha** (BD de teste com as categorias de origem e movimentos
  sintéticos em outubro e novembro):
  - o `observe(Nov)` dá o `summary` igual ao do Início;
  - o `pace` tem o mês anterior;
  - as médias estão vazias porque não há 3 meses (só outubro → `{cat: total de outubro}`);
  - ligar um reembolso muda `refunds.receivedCents`;
  - dispensar uma dica tira-a da lista.
- [ ] **Passo 2:** implementar → PASSA.
- [ ] **Passo 3:** commit `feat(analise): repositório que junta tudo por mês`.

### Tarefa 7: Gráficos

**Ficheiros:** criar `ui/charts/{PaceChart.kt,MonthsChart.kt,BalanceChart.kt,WeekdayChart.kt,CalendarHeat.kt}`;
juntá-los ao `DesignCatalog`; capturas.

**Interfaces (produz):** todos em `Canvas`, com animação de entrada por mola do `motionScheme`
(que respeita a escala de animação), `semantics { contentDescription = … }` com os números
formatados, e tema escuro e claro.
- `PaceChart(current: List<Long>, previous: List<Long>?, day: Int)`: a linha cheia na cor da
  marca até `day`, a tracejada esbatida para o mês anterior inteiro, e um ponto no `day`.
- `MonthsChart(history: List<MonthFlow>, selected: YearMonth, onSelect: (YearMonth) -> Unit)`:
  - barras de Saiu e uma linha de Entrou;
  - o mês selecionado fica realçado;
  - cada barra é um alvo de toque ≥ 48 dp com uma ação de semântica.
- `BalanceChart(points: List<Pair<LocalDate, Long>>)`: uma linha com área esbatida; o mínimo e o
  máximo ficam marcados.
- `WeekdayChart(averages: Map<DayOfWeek, Long>, peak: DayOfWeek?)`: 7 barras (seg–dom), com o
  pico na cor de aviso.
- `CalendarHeat(month: YearMonth, spend: Map<LocalDate, Long>, onDay: (LocalDate) -> Unit)`:
  - uma grelha semanal que começa à segunda;
  - a intensidade é proporcional ao gasto do dia, e os dias com gasto ≤ 0 ficam neutros.

- [ ] **Passo 1:** testes de UI: as descrições de semântica têm os números; tocar numa barra do
  `MonthsChart` chama `onSelect`; tocar num dia chama `onDay`.
- [ ] **Passo 2:** implementar. Gravar e **ver** as capturas do catálogo em escuro e claro.
- [ ] **Passo 3:** commit `feat(ui): gráficos da análise`.

### Tarefa 8: Início completo

**Ficheiros:** modificar `ui/home/{HomeViewModel.kt,HomeScreen.kt,CategoryBars.kt}`; criar
`ui/tips/TipCard.kt` e `ui/tips/TipText.kt` (as frases de cada `Tip` a partir de `strings.xml`);
capturas.

**O que muda:**
- **O ViewModel passa a usar o `AnalysisRepository`** em vez de calcular o resumo à parte. O
  saldo, os mosaicos e o chip continuam iguais.
- **«Ritmo do mês»**, logo depois dos mosaicos: o `PaceChart` e o texto
  `"Dia %1$d: gastaste %2$s, %3$d%% menos do que em %4$s até ao mesmo dia."` ou `"… mais …"`.
  Sem comparação: `"Dia %1$d: gastaste %2$s."`.
- **Barras com o traço da média** dos 3 meses, quando houver: uma marca vertical de 2 dp sobre a
  pista, na posição da média relativa ao máximo. A descrição da barra junta `", média %s"`.
- **Tocar numa barra de categoria** abre o detalhe da categoria (T10). «Por classificar» e
  «Outras» continuam a abrir Movimentos.
- **Cartão «Orçamentos»**, se houver orçamentos no mês:
  - cada um mostra o avatar, `"%1$s de %2$s"` e uma barra de progresso;
  - a barra fica na cor de aviso ≥ 80% e na de saída ≥ 100%.
- **Uma dica**, a primeira de `tips`: um `TipCard` com o ícone, o texto, a ação «Ver» (que leva
  ao sítio da dica) e um ✕ que a dispensa. Ao dispensar, o cartão sai com animação.
- **Frases das dicas** (`strings.xml`, com plurais onde houver contagens):
  - **A. Ritmo:**
    - `"Em %1$s já gastaste %2$s, mais do que em todo o mês de %3$s (%4$s), e ainda faltam %5$d dias."`
    - `"Em %1$s já gastaste %2$s, acima da tua média de %3$s, e ainda faltam %4$d dias."`
  - **D. Orçamento:**
    - `"Já usaste %1$d%% do orçamento de %2$s (%3$s de %4$s)."`
    - `"Passaste o orçamento de %1$s: %2$s de %3$s."`
  - **B. Fixos:**
    - `"%1$s subiu de %2$s para %3$s por mês (+%4$d%%)."`
    - `"Tens %1$d pagamentos fixos: %2$s por ano."`
  - **H. Dia caro:** `"Ao %1$s gastas %2$s vezes mais do que nos outros dias."`
  - **C. Pequenos gastos:** `"Os pequenos gastos deste mês somam %1$s. A este ritmo, %2$s por ano."`
  - **I. Apostas:** `"Apostas este mês: %1$s. Desde sempre: %2$s."`

- [ ] **Passo 1: testes que falham.**
  - **Dados r1–r3 mais um mês anterior** → aparece o texto do ritmo.
  - **Só um mês** → o texto sem comparação e nenhuma marca de média.
  - **Dica:** dispensar faz o cartão desaparecer e a chave ficar gravada.
  - **Orçamento:** um orçamento a 84% mostra a barra de aviso.
  - **Navegação:** tocar numa barra de categoria navega para o detalhe.
  - **Capturas:** o Início com o ritmo, as médias, os orçamentos e a dica, em escuro e claro.
- [ ] **Passo 2:** implementar → PASSA. Gravar e **ver** as capturas.
- [ ] **Passo 3:** commit `feat(ui): Início com ritmo do mês, médias, orçamentos e dica`.

### Tarefa 9: Separador Análise

**Ficheiros:**
- Criar `ui/analysis/{AnalysisViewModel.kt,AnalysisScreen.kt,Sections.kt}`.
- `AnalysisRoute` em `Routes.kt`.
- A barra de navegação passa a ter 3 itens (Início, Movimentos, Análise).
- O ícone `insights` e a string `"Análise"`.
- Testes e capturas.

**O que muda:**
- **Topo:** o `MonthHeader` e a troca de mês por setas.
- **Mês inicial:** o mês aberto no Início quando se troca de separador (estado partilhado na
  `WalIntelRoot`). Se não houver nenhum, é o último mês com dados.
- **Secções**, cada uma num `SectionCard` e escondida quando não tem dados:
  1. **«Dicas»:** todas as dicas do mês, dispensáveis.
  2. **«Últimos 6 meses»:** o `MonthsChart`; tocar num mês muda o mês da Análise.
  3. **«Onde gastas mais»:** os 5 comerciantes, cada um com `"%1$d visitas · média %2$s"`
     (plurais) e o total. Tocar abre Movimentos com a pesquisa por esse nome.
  4. **«Pequenos gastos»:** `"Compras até %s"`, o número, o total e `"A este ritmo dá %s por ano."`
  5. **«Pagamentos fixos»:**
     - os confirmados, com o total `"%1$s por mês, ou seja %2$s por ano"`;
     - os candidatos, com «Confirmar» e «Ignorar»;
     - um selo `"+%d%%"` nos que subiram;
     - «Ver ignorados», que mostra os ignorados com a opção de reativar.
  6. **«Recebido de pessoas»:** `"Reembolsos ligados"` com o total, e `"%d por ligar"`
     (plurais), que abre Movimentos com o filtro «Por classificar» e «Entradas».
  7. **«Por dia da semana»:** o `WeekdayChart` e o `CalendarHeat` do mês. Tocar num dia abre
     Movimentos desse mês com a pesquisa vazia, e esse dia fica em destaque no topo (a lista já
     agrupa por dia, por isso basta fazer scroll até ele).
  8. **«Saldo ao longo do tempo»:** o `BalanceChart` dos 6 meses.
  9. **«Apostas»:** só se houver uma categoria de apostas com movimentos. Mostra o depositado, o
     levantado e o líquido do mês e desde sempre.
- **Estados vazios:** sem dados, o mesmo `EmptyState` do Início, com «Importar».

- [ ] **Passo 1: testes que falham.**
  - Com dados de 3 meses aparecem as secções com dados; com 1 mês, as que dependem de
    histórico não aparecem.
  - «Confirmar» um fixo passa-o para os confirmados; «Ignorar» tira-o.
  - Tocar num mês do gráfico muda o título.
  - A barra de navegação tem 3 itens e o voltar a partir de Análise leva ao Início.
  - Capturas: a Análise com dados, em escuro e claro, e o estado vazio.
- [ ] **Passo 2:** implementar → PASSA. Gravar e **ver** as capturas.
- [ ] **Passo 3:** commit `feat(ui): separador Análise`.

### Tarefa 10: Detalhe da categoria e orçamentos

**Ficheiros:**
- Criar `ui/categories/{CategoryDetailScreen.kt,CategoryDetailViewModel.kt,BudgetSheet.kt}`.
- `CategoryDetailRoute(categoryId: Long, month: YearMonth)` (`@Serializable`, com o
  `YearMonthSerializer`).
- O resumo da importação (`ImportSheet`) passa a ter as linhas de orçamento.
- Testes e capturas.

**O que muda:**
- **Detalhe da categoria:**
  - no topo, o avatar, o nome, o total do mês e a média;
  - um gráfico de 6 meses da categoria (o `MonthsChart` em modo de série única);
  - o orçamento: `"Orçamento: %1$s de %2$s"` com a barra, ou «Definir orçamento»;
  - os movimentos da categoria nesse mês, com as `TransactionRow` (tocar abre o detalhe do
    movimento, como em Movimentos);
  - «Ver todos em Movimentos».
- **`BudgetSheet`:**
  - um campo de valor em euros com teclado numérico (vírgula decimal);
  - «Gravar»;
  - «Remover orçamento», quando já existe um;
  - a validação `"Escreve um valor maior que zero."`
- **Avisos ao importar:** o resumo da importação junta, para o mês do último movimento importado,
  as linhas `"%1$s: %2$d%% do orçamento"` para as categorias ≥ 80%.
- **Também nas Categorias:** o `CategoryEditor` ganha a linha «Orçamento mensal», que abre a
  mesma folha.

- [ ] **Passo 1: testes que falham.**
  - O detalhe mostra o total e os movimentos certos.
  - Definir um orçamento de 250,00 € grava 25000.
  - Remover apaga-o.
  - Uma importação que leva Refeições a 84% mostra a linha no resumo.
  - A rota sobrevive à recriação, porque é serializável.
  - Capturas: o detalhe com e sem orçamento, e a folha.
- [ ] **Passo 2:** implementar → PASSA. Gravar e **ver** as capturas.
- [ ] **Passo 3:** commit `feat(ui): detalhe da categoria e orçamentos`.

### Tarefa 11: Reembolsos (dica E)

**Ficheiros:** modificar `ui/transactions/{TransactionDetailSheet.kt,DetailViewModel.kt}`;
criar `ui/transactions/RefundSheet.kt`; testes e capturas.

**O que muda:**
- **Pergunta no detalhe:** num movimento `TRANSFER_IN` sem categoria e sem ligação, aparece a
  secção «De onde vem isto?» com dois botões:
  - **«É reembolso de…»:** abre a `RefundSheet` com os `refundCandidates`. Cada linha tem a data
    relativa, o nome, a categoria e o valor. Escolher chama `RefundRepository.link`, e a
    snackbar diz `"Ligado a %s"`;
  - **«É rendimento»:** abre o `CategoryPickerSheet` filtrado às categorias de entrada e
    categoriza como manual.
- **Crédito já ligado:** o detalhe mostra «Reembolso de <nome> (<data>)» e «Desligar», que chama
  `unlink`.
- **Despesa com reembolsos ligados:** o detalhe mostra
  `"Pagaste %1$s, recebeste %2$s → a tua parte: %3$s"`.
- **Na Análise:** «%d por ligar» continua a abrir Movimentos com esses créditos, e o detalhe de
  cada um mostra a pergunta.

- [ ] **Passo 1: testes que falham** (BD com um jantar −8000 a 18 Nov e um IPS +6000 a 20 Nov,
  sem categoria):
  - a pergunta aparece;
  - escolher o jantar → o crédito fica em Refeições, manual, e a despesa mostra
    «Pagaste 80,00 €, recebeste 60,00 € → a tua parte: 20,00 €»;
  - «Desligar» volta a «por classificar»;
  - «É rendimento» → «Outras entradas»;
  - num débito não aparece a pergunta;
  - capturas da pergunta e da folha.
- [ ] **Passo 2:** implementar → PASSA. Gravar e **ver** as capturas.
- [ ] **Passo 3:** commit `feat(ui): ligar reembolsos às despesas`.

### Tarefa 12: Resumo do mês (dica G)

**Ficheiros:**
- Dependências do WorkManager e do hilt-work (confirmar as versões estáveis).
- Criar `recap/{RecapWorker.kt,RecapNotifier.kt,RecapScheduler.kt}` e
  `ui/recap/{RecapScreen.kt,RecapViewModel.kt}`.
- `RecapRoute(month: YearMonth)`.
- No manifesto: `POST_NOTIFICATIONS` e a inicialização do WorkManager pela Hilt (desligar o
  inicializador por omissão e `Configuration.Provider` na `WalIntelApplication`).
- Na `MainActivity`: o extra que abre o resumo.
- Nas definições: o interruptor.
- Testes.

**O que muda:**
- **`RecapScheduler`:** agenda um `PeriodicWorkRequest` de 24 h com nome único (`KEEP`), no
  arranque, se o resumo estiver ligado. Se o desligares, cancela-o.
- **`RecapWorker`:**
  - só atua se o dia for 1, 2 ou 3, se `lastRecapMonth != mês anterior`, se o resumo estiver
    ligado e se houver movimentos;
  - calcula o `monthRecap(mês anterior, último movimento)`;
  - publica a notificação e grava `lastRecapMonth`;
  - sem autorização de notificações, só grava, para não tentar todos os dias;
  - nunca rebenta: apanha os erros e devolve `Result.success()`.
- **Texto da notificação:**
  - `"%1$s: entrou %2$s, saiu %3$s, sobrou %4$s."`, mais `" Maior subida: %1$s (+%2$d%%)."`
    quando houver;
  - com `needsImport`: `"Importa o extrato para fechar %s."`
  - canal `"Resumo do mês"`;
  - tocar abre `RecapRoute`.
- **Autorização:** pede-se `POST_NOTIFICATIONS` (API 33+) ao ligar o interruptor e uma vez por um
  cartão dispensável na Análise: «Recebe o resumo do mês no dia 1» com «Ativar».
- **`RecapScreen`:** uma sequência animada de 4 cartões que avança a tocar, com indicador de
  página:
  1. Entrou, Saiu e Sobrou com dígitos que rolam;
  2. a maior subida;
  3. a categoria onde mais gastaste;
  4. os pequenos gastos e os fixos.

  Tem «Fechar», e no fim «Ver a análise», que abre a Análise nesse mês.

- [ ] **Passo 1: testes que falham.**
  - **`RecapWorker`** (com `TestListenableWorkerBuilder` e um relógio fixo):
    - a 1 Dez com dados de novembro → notifica uma vez;
    - a 2 Dez não volta a notificar;
    - a 15 Dez nada;
    - desligado nada;
    - sem dados nada;
    - com o último movimento a 20 Nov → o texto «Importa o extrato para fechar Novembro».
  - **`RecapScreen`:** avança pelos 4 cartões e «Ver a análise» navega.
  - **Captura** do primeiro cartão.
- [ ] **Passo 2:** implementar → PASSA. `./gradlew :app:assembleRelease`, e ver as regras do R8
  para o worker.
- [ ] **Passo 3:** commit `feat(resumo): notificação e ecrã do resumo do mês`.

### Tarefa 13: Definições das dicas e versão 0.2.0

**Ficheiros:** `ui/settings/{SettingsScreen.kt,SettingsViewModel.kt}`, `app/build.gradle.kts`;
testes e capturas.

**O que muda:**
- **Secção «Dicas»** nas definições:
  - «Pequeno gasto até» (um valor em euros, por omissão 5,00 €);
  - «Alerta de ritmo a partir de uma média de» (20,00 €);
  - «Dia caro a partir de» (1,8×, com um slider de 1,2× a 3,0× em passos de 0,1);
  - o interruptor «Resumo do mês»;
  - «Voltar a mostrar as dicas dispensadas», que chama `TipRepository.resetAll`.
- **Versão:** `versionName "0.2.0"`, `versionCode 3`.

- [ ] **Passo 1: testes que falham.** Mudar o limiar dos pequenos gastos para 3,00 € muda a
  secção da Análise; repor as dicas faz voltar uma dispensada.
- [ ] **Passo 2:** implementar → PASSA. `./gradlew :app:packageRelease` gera
  `dist/WalIntel-0.2.0.apk`.
- [ ] **Passo 3:** commit `feat(definicoes): limiares das dicas e versão 0.2.0`.
- [ ] **Passo 4 (com confirmação do utilizador):** juntar ao `main`, fazer push e criar a release
  `v0.2.0` com o APK. A 0.1.1 instalada encontra-a em «Procurar atualizações».

---

## Estado

- Branch `plano-2-estatisticas` (worktree `.claude/worktrees/plano-2-estatisticas`), a partir
  do `main` (`3dfc59b`).
- **Tarefas 1–12 feitas e revistas. Tarefa 13:** passos 0–3 feitos e revistos (versão 0.2.0,
  `versionCode 3`); o APK assinado com a chave da 0.1.x sai em `dist/WalIntel-0.2.0.apk`.
- **Revisão final de todo o branch** e uma vaga de correções:
  - um só predicado do `:core`, `isComparable`, decide que meses entram em comparações (ritmo,
    médias, projeção dos pequenos gastos, dicas e a maior subida do resumo): fica de fora o
    primeiro mês começado depois do dia 5 e um mês cortado por um buraco nas importações;
  - as médias por dia da semana usam só os dias que há quando o histórico tem menos de 91 dias
    («Média desde …»);
  - o resumo abre o seletor de ficheiros a partir de «Importa o extrato…», e a Análise de um mês
    anterior ao último tem «Ver o resumo de …»;
  - um teste abre um ficheiro da versão 1 da base de dados com o construtor da própria app;
  - orçamento exatamente no limite («Chegaste…»), pequenos gastos só com gasto positivo,
    comerciantes filtrados pelo mês, média não positiva escondida no detalhe da categoria;
  - os dados de teste e a documentação passaram a usar valores e nomes inventados.
- **Falta, só com autorização do utilizador:**
  - o passo 4 da Tarefa 13 (juntar ao `main`, push e a release v0.2.0);
  - decidir se o histórico público é reescrito, porque o commit `3dfc59b` ainda tem os dados de
    teste antigos; os commits deste branch têm o email do autor, a confirmar antes de um push.
- **Por fazer no telemóvel:** instalar a 0.2.0 por cima da 0.1.1 e ver que nada se perde, o
  resumo do mês e o ecrã de detalhe da categoria quando a análise falha.
- **Decisões tomadas durante a execução:** em
  `.superpowers/sdd/2026-12-02-walintel-plano-2-estatisticas/progress.md` (local; R1–R15).
