# WalIntel — plano 3: cartão refeição e acertos (0.3.0)

> **Para agentes:** SUB-SKILL OBRIGATÓRIA: superpowers:subagent-driven-development, tarefa a
> tarefa. Passos com `- [ ]`. No fim de cada tarefa: commit e ledger
> (`.superpowers/sdd/2026-12-03-walintel-plano-3-contas-e-acertos/progress.md`).

**Objetivo:**
- importar o `.xls` do cartão refeição como uma segunda conta, com saldo calculado;
- marcar compras como «de outra pessoa» e pagamentos dessa pessoa, e ver quanto ela deve.

**Arquitetura:** a dos planos 1 e 2.
- **`:core`:**
  - um leitor `.xls` (BIFF8) novo, ao lado do `XlsxReader`;
  - o formato do cartão;
  - o saldo acumulado;
  - a parte própria de cada movimento e o saldo por pessoa.
- **`:app`:**
  - base de dados **versão 3** (migração automática 2→3 testada a partir do `2.json`);
  - o importador ramifica por conta;
  - `toMovement` passa a dar a parte própria;
  - ecrãs novos no detalhe, na seleção múltipla e na Análise.

**Design:** `docs/2026-12-03-walintel-contas-e-acertos-design.md`. É a fonte de verdade para os
textos, as regras e os casos.

**Ponto de partida:** o branch `plano-3-contas`, criado a partir do `main` publicado
(`5eb0715`). Worktree `.claude/worktrees/plano-3-contas`.

## Restrições globais

- Valem todas as dos planos 1 e 2:
  - Kotlin em inglês; textos pt-PT (tu) em `strings.xml`, com plurais;
  - dinheiro em `Long` cêntimos; `:core` sem Android;
  - ecrãs sem estado, com ViewModel e `StateFlow`; molas do `motionScheme`;
  - capturas Roborazzi gravadas e **vistas**;
  - os testes com BD fecham o `ViewModelStore` e o app scope antes da BD;
  - testes Robolectric que esperam por um `StateFlow` fazem `shadowOf(Looper.getMainLooper()).idle()`
    dentro do `waitUntil` (a falha de CI da 0.2.1);
  - nenhum `CoroutineWorker` ou trabalho que sobreviva ao `tearDown`.
- **Sem dependências novas.**
- **PRIVACIDADE (rígido):**
  - o ficheiro real `descarga.xls` (raiz do repositório principal, ignorado pelo `/*.xls`) e
    `amostras_reais/` **nunca** são abertos, lidos, copiados ou impressos por subagentes;
  - os testes usam dados inventados: lojas fictícias, valores redondos inventados e nomes como
    «Mãe» ou «INÊS EXEMPLO»; nunca «João»;
  - o `.xls` de teste é gerado por código, nunca a partir do real;
  - só o controlador corre o `RealSamplesTest`, e só imprime contagens.
- **Gastar** continua a ser `Movement.spendCents()`, mas sobre a **parte própria** (Tarefa 4).
- **Saldo:** nunca se somam saldos de contas diferentes.
- A app instalada tem dados reais: **atualizar de 0.2.1 para 0.3.0 não pode perder nada.** Os
  movimentos existentes ficam com `account = CHECKING`.
- **No fim de cada tarefa:** `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug` sem
  erros, depois commit (com `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`) e ledger.
  Email de commit: o noreply, já na config local do worktree.
- **Versão no fim:** `versionName "0.3.0"`, `versionCode 5`. Publicar só depois de o utilizador
  confirmar.

## Pontos de atenção (testes a fixar)

1. **Duas compras iguais no mesmo dia** no `.xls` dão dois movimentos. Reimportar o mesmo ficheiro
   dá 0 novos. Um ficheiro mais recente que se sobrepõe só acrescenta as linhas novas (Tarefa 3).
2. **Um ficheiro mais antigo importado depois** (enche um buraco) recalcula os saldos de todo o
   cartão. Os saldos guardados ficam iguais aos de importar tudo de uma vez (Tarefa 3).
3. **Atualizar de 0.2.1:** a migração 2→3 mantém movimentos, categorias, regras, ligações e
   orçamentos, e todos os movimentos ficam `CHECKING` (Tarefa 3).
4. **Uma compra só em parte de outra pessoa:** o resumo do mês, as categorias, os orçamentos e as
   dicas contam só a parte própria. Uma compra inteira de outra pessoa não aparece em nenhum
   destes (Tarefa 4).
5. **Ficheiros inválidos:**
   - um `.xls` corrompido, cortado ou com ciclos na FAT dá `NOT_SPREADSHEET`, sem crash nem ciclo
     infinito;
   - um `.xls` que não é do cartão dá `UNKNOWN_FORMAT`;
   - o `.xlsx` da conta à ordem continua a importar como antes (Tarefas 1 e 2).

---

### Task 1: Leitor `.xls` (`:core`)

**Ficheiros:**
- Criar `core/src/main/kotlin/pt/walintel/core/xls/XlsReader.kt` (contentor CFB e registos BIFF8).
- Criar `core/src/test/kotlin/pt/walintel/core/xls/XlsReaderTest.kt` e um construtor de `.xls`
  de teste em `core/src/test/kotlin/pt/walintel/core/xls/TestXls.kt`.

**Interfaces:**
- Produz:
  - `object XlsReader { fun readFirstSheet(bytes: ByteArray): List<List<String?>> }`. Devolve as
    mesmas linhas e colunas que o `XlsxReader.readFirstSheet`: texto das células e números como
    texto, sem notação científica (`"12.5"`, `"3"`). Linhas e células vazias ficam `null` ou
    vazias, como no `XlsxReader`;
  - `class XlsException(message: String) : Exception(message)`;
  - `fun isXls(bytes: ByteArray): Boolean` (assinatura `D0 CF 11 E0 A1 B1 1A E1`).
- **Registos mínimos:** BOF, BOUNDSHEET (encontrar a primeira folha), SST com CONTINUE (strings
  que atravessam registos, compressed e UTF-16), LABELSST, LABEL, NUMBER, RK, MULRK, EOF.
- **Contentor CFB:**
  - cabeçalho; FAT por DIFAT, incluindo DIFAT estendida;
  - diretório; stream `Workbook` (ou `Book`); mini-stream para streams < 4096 bytes.
- **Limites:** como o `XlsxReader`:
  - tamanho máximo de entrada;
  - número máximo de células e de caracteres;
  - deteção de ciclos em cadeias FAT e miniFAT (conjunto de setores visitados);
  - setores fora do ficheiro → `XlsException`.

- [ ] **Passo 1: construtor de teste.** `TestXls.build(rows: List<List<Any?>>): ByteArray`
  escreve um CFB mínimo com um stream `Workbook` BIFF8, com strings no SST e números em NUMBER e
  RK. Tem de suportar um SST que obrigue a CONTINUE (por exemplo 300 strings longas) e um
  workbook acima e abaixo de 4096 bytes, para cobrir a FAT normal e o mini-stream.
- [ ] **Passo 2: testes que falham** (`XlsReaderTest`):
  - `readsTextAndNumbers`: `[["Data Operação","Montante"],["01-02-2026","-12,50 EUR"],[null, 3.0]]`
    → as mesmas linhas, com `"3"` para 3.0;
  - `readsSharedStringsAcrossContinue`;
  - `readsUtf16Strings`: «Operação», «Descrição»;
  - `readsSmallWorkbookFromMiniStream` e `readsLargeWorkbook`;
  - `rejectsNonCfb`, `rejectsTruncated`, `rejectsFatCycle`, `rejectsSectorOutOfRange`,
    `rejectsOversized`: todos `XlsException`, sem pendurar (`@Test(timeout = 5000)`);
  - `isXlsDetectsSignature`.
- [ ] **Passo 3:** implementar até passar.
- [ ] **Passo 4:** gate e commit `feat(core): leitor de .xls`.

---

### Task 2: Formato do cartão, contas e saldo acumulado (`:core`)

**Ficheiros:**
- Modificar `core/.../statement/Statement.kt`, `core/.../statement/Description.kt` (enum) e
  `core/.../importing/ImportPlan.kt`.
- Criar `core/.../statement/CardStatement.kt` e `core/.../importing/RunningBalance.kt`.
- Testes: `CardStatementTest.kt`, `ImportPlanTest.kt` e `RunningBalanceTest.kt`.

**Interfaces:**
- **Consome:** `XlsReader.readFirstSheet` e `isXls` (Tarefa 1).
- **Produz:**
  - `enum class Account { CHECKING, MEAL_CARD }` em `pt.walintel.core.statement`;
  - `TransactionKind.MEAL_CARD_LOAD`, um valor novo, no fim do enum;
  - em `StatementRow`, dois campos novos com valores por omissão: `account: Account = CHECKING`
    e `occurrence: Int = 0`;
  - `StatementRow.key()`:
    - `CHECKING`: igual a hoje, para as chaves guardadas continuarem a bater;
    - `MEAL_CARD`: `"MC|$bookingDate|$valueDate|${descriptionKey(description)}|$amountCents|$occurrence"`;
  - `ParsedStatement` ganha o campo `account: Account = CHECKING`;
  - `fun parseCardStatement(sheet: List<List<String?>>): ParsedStatement`:
    - lança `UnknownFormatException` sem o cabeçalho `Data Operação | Data Valor | Descrição |
      Montante`, procurado nas primeiras 30 linhas e comparado com `normalize`;
    - datas `dd-MM-yyyy`;
    - montantes `-12,34 EUR`, `150,00 EUR` e `1.234,56 EUR` (o sufixo `EUR` é opcional);
    - linhas com data ou montante ilegível vão para `invalid`;
    - linhas totalmente vazias são ignoradas;
    - `balanceAfterCents = 0` (é calculado na importação);
    - `occurrence` = índice entre as linhas com a mesma data, data valor, descrição e montante,
      contando do fundo do ficheiro (o mais antigo) para cima. Assim, um ficheiro mais recente com
      mais linhas no topo não muda o `occurrence` das antigas;
  - `readStatement(bytes)` escolhe pelo conteúdo:
    - `isXls` → `parseCardStatement(XlsReader…)`;
    - zip → `parseStatement(XlsxReader…)`;
    - outra coisa → `ImportError.NOT_SPREADSHEET`.
  - `ImportError.NOT_XLSX` passa a chamar-se `NOT_SPREADSHEET`. Atualizar quem usa o nome e o
    texto, que deixa de falar só de `.xlsx`.
  - `planImport`:
    - nas linhas `MEAL_CARD`, o `ParsedDescription` é `kind` = `PURCHASE` se `amount < 0`,
      senão `MEAL_CARD_LOAD`; `merchant = normalize(description)`; `counterparty = null`;
      `code = null`;
    - as regras correm como hoje;
    - a assinatura de `planImport` mantém-se.
  - `fun runningBalances(amounts: List<Long>): List<Long>?`: somas acumuladas, pela ordem dada;
    `null` se alguma for negativa.
- **Chave do cartão:** `n` em `MC|…|$n` é o `occurrence` acima. Corrige o design, que dizia «na
  ordem do ficheiro»: contar do mais antigo é o que mantém as chaves estáveis entre ficheiros
  sobrepostos.

- [ ] **Passo 1: testes que falham.**
  - `parsesCardSheet`: um `TestXls` com as linhas de título, o cabeçalho e 4 movimentos (uma
    compra «PASTELARIA EXEMPLO» `-3,20 EUR`, um carregamento `150,00 EUR`, e duas compras iguais
    «CANTINA EXEMPLO» `-6,50 EUR` no mesmo dia) → 4 linhas `MEAL_CARD`, com occurrences 0 e 1 nas
    duas iguais;
  - `occurrenceIsStableWhenNewerRowsAreAdded`;
  - `cardRowsWithBadDateOrAmountAreInvalid`;
  - `unknownXlsIsUnknownFormat`; `xlsxStillParsesAsChecking`; `garbageIsNotSpreadsheet`;
  - `checkingKeyUnchanged`: a chave de uma linha `CHECKING` é igual à string de hoje;
  - `cardPlanKinds`: `PURCHASE` e `MEAL_CARD_LOAD`, merchant normalizado, sem counterparty;
  - `runningBalances`: `[150_00, -3_20, -6_50]` → `[150_00, 146_80, 140_30]`; `[-1]` → `null`.
- [ ] **Passo 2:** implementar até passar.
- [ ] **Passo 3:** gate e commit `feat(core): extrato do cartão refeição`.

---

### Task 3: Base de dados v3 e importação do cartão (`:app`)

**Ficheiros:**
- Modificar:
  - `data/db/{Entities.kt,Daos.kt,WalIntelDatabase.kt,Converters.kt}`;
  - `importing/StatementImporter.kt`;
  - `data/DatabaseSeeder.kt` e `core/.../rules/Defaults.kt` (categoria «Subsídio de refeição»);
  - `ui/importing/*`, para o resumo com a conta e o texto de `NOT_SPREADSHEET`.
- Testes: `MigrationTest.kt`, `StatementImporterTest.kt`, `SeederTest.kt`; acrescentar `.xls` ao
  `RealSamplesTest.kt`.
- `app/schemas/.../3.json`, exportado.

**Interfaces:**
- Consome: Tarefa 2.
- **Esquema v3** (`AutoMigration(2, 3)`; colunas novas com `@ColumnInfo(defaultValue = …)`):
  - `transactions`:
    - `account TEXT NOT NULL DEFAULT 'CHECKING'`;
    - `personId INTEGER NULL`, com FK para `people.id` `ON DELETE SET NULL`;
    - `personShareCents INTEGER NULL`;
    - índices em `account` e em `personId`;
  - `imports`: `account TEXT NOT NULL DEFAULT 'CHECKING'`;
  - `people(id INTEGER PK autoincrement, name TEXT NOT NULL)`, com `name` único sem distinguir
    maiúsculas (`COLLATE NOCASE`);
  - `person_rules(counterpartyKey TEXT PK, personId INTEGER NOT NULL)`, com FK `CASCADE`.
- **Importador:**
  - **conta à ordem:** como hoje;
  - **cartão:**
    - os movimentos já guardados vêm de `dao.between(from, to)`, só `MEAL_CARD`;
    - a ordem no dia é a do ficheiro, do mais antigo para o mais recente: novos no fim dos
      guardados do mesmo dia, sem `orderWithinDay`;
    - depois de inserir, ainda na mesma transação, recalcula `balanceAfterCents` de **todos** os
      `MEAL_CARD`, ordenados por data, `orderInDay` e `id`, com `runningBalances`. Se der `null`,
      grava os saldos acumulados na mesma, porque o aviso é da interface (Tarefa 5);
    - `ImportEntity.account = MEAL_CARD`.
  - **Categoria dos carregamentos:** um `MEAL_CARD_LOAD` sem categoria de regra recebe a categoria
    com `key = "meal_allowance"`. O seeder cria-a («Subsídio de refeição», `INCOME`, ícone
    `restaurant`) nas instalações novas e, nas existentes, quando não existe.
  - **Regras de pessoa:** um crédito novo com `counterparty` cuja `counterpartKey` esteja em
    `person_rules` fica com esse `personId` e `personShareCents = null`.
  - `ImportResult` ganha `account: Account`.
  - O ecrã de importação diz «Cartão refeição» ou «Conta à ordem» no resumo.
- **DAO:**
  - `TransactionDao`: `mealCardOrdered()` e `setBalance(id, cents)`;
  - o `observe` da lista e o filtro ganham parâmetros para conta e pessoa. Os valores usados
    pelas Tarefas 5 e 6 são `account: Account?` e `personId: Long?`.

- [ ] **Passo 1: testes que falham.**
  - `MigrationTest.migrates2To3KeepsEverything`: a partir do `2.json`, com movimentos, uma
    ligação de reembolso e um orçamento → tudo mantido, `account = CHECKING`, `personId` nulo;
  - `importsCardFile`: os saldos são as somas acumuladas e a categoria do carregamento é
    «Subsídio de refeição»;
  - `reimportingCardAddsNothing`;
  - `overlappingNewerCardFileAddsOnlyNewRows`;
  - `olderCardFileFillsGapAndRecomputesBalances`: saldos iguais aos de importar o ficheiro
    completo;
  - `twoIdenticalPurchasesSameDayStayTwo`;
  - `checkingImportUnchanged`;
  - `personRuleTagsNewCredit`;
  - `seederAddsMealAllowanceToExistingInstall`.
- [ ] **Passo 2:** implementar até passar. Exportar o `3.json`.
- [ ] **Passo 3:** `RealSamplesTest` aceita também `.xls` em `amostras_reais/`. Para um `.xls`
  verifica:
  - zero inválidos;
  - reimportar dá 0 novos;
  - todos os saldos acumulados ≥ 0.

  Só contagens. Os subagentes não o correm com dados reais: a pasta não existe no worktree.
- [ ] **Passo 4:** gate e commit `feat(data): base de dados v3 e importação do cartão`.

---

### Task 4: Parte própria, contas e acertos na análise

**Ficheiros:**
- Modificar `core/.../analysis/{Movement.kt,Series.kt}`, `app/.../analysis/{AnalysisRepository.kt,MonthAnalysis.kt}`.
- Criar `core/.../analysis/Settle.kt` e `app/.../data/PersonRepository.kt`.
- Testes: `SeriesTest.kt`, `InsightsTest.kt`, um novo `SettleTest.kt`, `AnalysisRepositoryTest.kt`
  e `RepositoriesTest.kt`.

**Interfaces:**
- Consome: Tarefa 3.
- **Produz (`:core`):**
  - `Movement` ganha `account: Account`. O seu `amountCents` passa a ser a **parte própria**,
    calculada por `ownAmountCents(amount, personId, personShareCents)`:
    - sem pessoa: `amount`;
    - débito com pessoa: `amount + (personShareCents ?: -amount)`, limitado a `[amount, 0]`;
    - crédito com pessoa: `0`.
  - `Movement` ganha também `fullAmountCents` (o valor do banco), usado pelos saldos.
  - Os movimentos com parte própria `0` e pessoa **ficam fora** da lista de análise. Só os
    saldos os veem.
  - `isComparable`/`comparableMonthsBefore` usam só os movimentos `CHECKING` quando existe algum;
    senão usam todos.
  - `endOfDayBalances(ms, from, to)` mantém-se e passa a ser chamada com uma só conta.
  - `data class PersonBalance(val personId: Long, val owedCents: Long, val paidCents: Long)`,
    com `val balanceCents get() = owedCents - paidCents`.
  - `fun personBalances(items: List<PersonItem>): List<PersonBalance>`, com
    `data class PersonItem(val personId: Long, val amountCents: Long, val shareCents: Long?)`:
    - débitos somam a parte a `owed`;
    - créditos somam o montante a `paid`;
    - em todo o histórico; ordenado por `balanceCents` descendente e depois por `personId`.
- **Produz (`:app`):**
  - `MonthAnalysis`:
    - `balances` passa a `balances: Map<Account, List<Pair<LocalDate, Long>>>`;
    - novos `cardBalanceValid: Boolean` (`runningBalances` dos `MEAL_CARD` ≠ `null`) e
      `people: List<PersonBalance>`.
  - `RefundsSummary.toLinkCount`: créditos com pessoa e `MEAL_CARD_LOAD` não contam;
    `toLinkFilter` exclui ambos (`excludeKinds += MEAL_CARD_LOAD`; novo campo
    `TransactionFilter.noPerson = true`).
  - `PersonRepository`:
    - `observeAll(): Flow<List<PersonEntity>>`;
    - `create(name): Long`; `delete(id)`, só se não tiver movimentos;
    - `assign(txIds: Collection<Long>, personId: Long?)`, que põe `personShareCents = null`;
    - `setShare(txId, cents: Long?)`;
    - `addRule(counterpartyKey, personId)`;
    - `assign` num crédito ligado como reembolso desliga-o primeiro.
  - `AnalysisInputs` ganha `people: List<PersonEntity>`.
  - O `HomeViewModel` lê `balanceCents` do último `CHECKING` e novos `cardBalanceCents` /
    `cardBalanceDate` do último `MEAL_CARD`, só quando `cardBalanceValid`.

- [ ] **Passo 1: testes que falham.**
  - `ownAmount`: `-50_00` com parte `30_00` → `-20_00`; parte `null` → `0` (fica fora); crédito
    com pessoa → fora;
  - `summaryCountsOnlyOwnShare` (ponto 4): resumo, categoria, orçamento e `spendCents`;
  - `comparableUsesCheckingOnly`: um mês só com movimentos do cartão no início não é comparável;
  - `balancesPerAccountNeverMixed`;
  - `personBalances`: compras 30 + 20, pagamento 45 → deve 5; pagamento a mais → negativo;
  - `toLinkSkipsPersonCreditsAndLoads`;
  - `assignUnlinksRefund`;
  - `homeShowsBothBalances` e `homeHidesInvalidCardBalance`.
- [ ] **Passo 2:** implementar até passar.
- [ ] **Passo 3:** gate e commit `feat(analysis): parte própria, contas e acertos`.

---

### Task 5: Interface das contas

**Ficheiros:** `ui/home/*`, `ui/analysis/*` (gráfico do saldo), `ui/transactions/*` (linha,
filtro, detalhe), `res/values/strings.xml`. Testes e capturas desses ecrãs.

**Interfaces:**
- Consome: as Tarefas 3 e 4.
- **Início:** duas linhas de saldo, «Conta à ordem · a %s» e «Cartão refeição · a %s». A do
  cartão só aparece com `cardBalanceCents != null`. Sem movimentos do cartão, fica como hoje.
- **Análise:**
  - «Saldo ao longo do tempo» ganha um `SingleChoiceSegmentedButtonRow` «Conta à ordem / Cartão
    refeição», só quando há as duas contas;
  - com o cartão inválido, o gráfico do cartão dá lugar ao texto do design: «O saldo do cartão
    precisa do extrato completo, desde a criação do cartão».
- **Lista de movimentos:**
  - as linhas `MEAL_CARD` têm um indicador pequeno (ícone `restaurant` com a descrição «Cartão
    refeição»);
  - o filtro ganha «Conta»: Todas, Conta à ordem, Cartão refeição. Com uma conta escolhida
    aparece um chip removível; `TransactionFilter.account: Account? = null`.
- **Detalhe:** linha «Conta». No cartão, a linha do saldo diz «Saldo depois (calculado)».
- **Importar:** o resumo diz a conta.

- [ ] **Passo 1:** testes Compose:
  - `homeShowsCardBalance`;
  - `accountFilterChipRemovable`;
  - `cardRowShowsIndicator`;
  - `balanceChartSwitchesAccount`;
  - `invalidCardBalanceShowsNote`;
  - o detalhe com a linha «Conta».
- [ ] **Passo 2:** implementar. Gravar e **ver** as capturas do Início, da Análise (saldo), da
  lista com o cartão e do detalhe.
- [ ] **Passo 3:** gate e commit `feat(ui): conta à ordem e cartão refeição`.

---

### Task 6: Interface dos acertos e versão 0.3.0

**Ficheiros:**
- `ui/transactions/{TransactionDetailSheet.kt,DetailViewModel.kt,TransactionsScreen.kt,TransactionsViewModel.kt}`;
- um `PersonPickerSheet.kt` novo;
- `ui/analysis/*` (secção «Acertos»);
- `strings.xml` e `app/build.gradle.kts`.

**Interfaces:**
- Consome: `PersonRepository` e `MonthAnalysis.people` (Tarefa 4).
- **Detalhe de um débito:**
  - «É de outra pessoa» abre o `PersonPickerSheet` (lista + «Nova pessoa»);
  - com pessoa, mostra «De: Mãe · parte dela 30,00 €», com «Mudar parte» (campo de valor, de 0 ao
    valor da compra; vazio = tudo) e «Já não é de ninguém».
- **Detalhe de um crédito** (não `SALARY`, não `MEAL_CARD_LOAD`, não ligado):
  - «Pagamento de…» abre o mesmo seletor;
  - com `counterparty`, reutiliza o `RuleQuestionDialog`: «Sempre que vier de X» chama
    `addRule`; «Só esta» não.
  - Um crédito com pessoa esconde «De onde vem isto?» e «Ligar a uma despesa», e vice-versa.
- **Seleção múltipla:** ação «É de…» → seletor → `assign(ids, personId)` para os débitos
  selecionados; os créditos selecionados são ignorados, com um snackbar que diz quantos.
- **Análise:**
  - a secção «Acertos», depois de «Reembolsos e devoluções», só aparece quando
    `people.isNotEmpty()`;
  - mostra uma linha por pessoa com o texto do design («A Mãe deve-te 23,40 €», «Contas certas
    com a Mãe», «Deves 5,00 € à Mãe»);
  - ao tocar, abre a lista com `TransactionFilter(personId = id)`, com o chip removível
    «De: Mãe».
- **Lista filtrada por pessoa:**
  - no topo, um cartão com o saldo, o total das compras e o total pago;
  - no menu, «Apagar pessoa», ativo só sem movimentos.
- **Versão:** `versionName "0.3.0"`, `versionCode 5`.

- [ ] **Passo 1:** testes:
  - `markPurchaseAsPersonsExcludesFromSpend` (ponta a ponta: detalhe → Análise);
  - `partialShare`;
  - `paymentWithAlwaysCreatesRule`;
  - `multiSelectAssignsOnlyDebits`;
  - `settleSectionTexts` (os três textos);
  - `personFilterChipAndHeader`;
  - `deletePersonOnlyWhenEmpty`.
- [ ] **Passo 2:** implementar. Gravar e **ver** as capturas do detalhe com pessoa, do seletor,
  da secção «Acertos» e da lista por pessoa.
- [ ] **Passo 3:** `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`.
- [ ] **Passo 4:** commit `feat(ui): acertos com pessoas`.
- [ ] **Passo 5:** `./gradlew :app:packageRelease` → `dist/WalIntel-0.3.0.apk`, com o
  certificado `4d4a0a9b…e7c70b`. Nunca abrir nem imprimir o keystore.

## Estado

- Plano escrito a 2026-12-03. Design aprovado pelo utilizador (com o saldo do cartão calculado).
- Tarefas 1–6 feitas e revistas, cada uma com a sua revisão; revisão final do branch com uma ronda de
  correções (`fix: acertos e contas, revisão final`), aprovada.
- `dist/WalIntel-0.3.0.apk` gerado e com o certificado `4d4a0a9b…e7c70b`. A importação de um extrato
  real do cartão foi verificada localmente, só com contagens.
- Próximo passo: perguntar ao utilizador antes do push e da release no GitHub (commit único por cima
  do `main`, autor noreply).
