# WalIntel — plano 1: a base (0.1.0)

> **Para agentes:** SUB-SKILL OBRIGATÓRIA: usar superpowers:subagent-driven-development
> (recomendado) ou superpowers:executing-plans, tarefa a tarefa. Passos com `- [ ]`. No fim de
> cada tarefa: commit e atualizar o ledger (secção «Estado» no fim deste ficheiro; com subagentes,
> `.superpowers/sdd/walintel-plano-1/progress.md`).

**Objetivo:** uma primeira versão instalável. Importa o Excel do banco sem duplicados, mostra e
pesquisa os movimentos, categoriza-os por regras (de origem e aprendidas), tem categorias
customizáveis, um Início com saldo, Entrou/Saiu/Sobrou e Por categoria, e atualiza-se dentro da
app. Tudo com o sistema de design Material 3 Expressive da WalIntel.

**Arquitetura:** há dois módulos.
- **`:core`** é Kotlin puro (JVM) e tem toda a lógica dos números: ler o `.xlsx`, interpretar o
  extrato e as descrições, as regras, o planeamento da importação e o resumo do mês. Os testes
  correm em segundos.
- **`:app`** é Android: Room + DataStore, serviços (importador, aprendizagem de regras,
  atualizador), ecrãs Compose com ViewModels (Hilt) que expõem `StateFlow`, Navigation 3, e a
  receção de ficheiros pela `MainActivity`.

**Tecnologia:** Kotlin 2.4, AGP 9.5, Jetpack Compose (BOM 2026.11.01) com Material3 1.5.0
(Expressive), Navigation 3, Hilt + KSP, Room, DataStore, OkHttp, kotlinx.serialization. Testes
com JUnit 4, kotlin-test, Robolectric, Roborazzi, Turbine e MockWebServer.

**Design:** `docs/2026-12-02-walintel-design.md` (lê-lo primeiro: as regras dos números estão em
«Chamadas minhas» e o aspeto em «Design visual»).

## Restrições globais

- **JDK:** no Git Bash, antes de qualquer `./gradlew`, correr
  `export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"` (JDK 21). O `java` do PATH é o
  1.8 e não serve. O `local.properties` (ignorado) tem
  `sdk.dir=<caminho do Android SDK>`.
- **Versões:** todas em `gradle/libs.versions.toml`. A Tarefa 1 confirma as estáveis mais
  recentes nas páginas oficiais (`developer.android.com/jetpack/androidx/versions`,
  `kotlinlang.org`, as notas do AGP). À data: AGP 9.5.x, Kotlin 2.4.x, Compose BOM 2026.11.01,
  `material3` 1.5.0, `navigation3` 1.2.x. O wrapper do Gradle fica na versão que o AGP pede.
- **App:** `applicationId` e `namespace` `pt.walintel`; `versionName "0.1.0"`, `versionCode 1`;
  `minSdk 28`; `compileSdk`/`targetSdk 37`; `android:allowBackup="false"`; um só APK (sem
  `splits`).
- **Módulos:** o `:core` é `kotlin("jvm")` e **não pode depender do Android**. O `:app` depende do
  `:core` e das *test fixtures* do `:core` (plugin `java-test-fixtures`).
- **Línguas:** o código está em inglês. Os textos da UI estão em português de Portugal, **todos**
  em `app/src/main/res/values/strings.xml`, com `<plurals>` para o singular e o plural, e tratam
  o utilizador por tu. A única exceção são as tabelas de formatação de `:core/format`.
- **Dados:** o dinheiro é sempre `Long` em cêntimos (nunca `Double` para guardar ou somar). As
  datas são `LocalDate` e os meses `YearMonth`.
- **Nenhum dado pessoal no repositório.** Os extratos reais ficam só em `amostras_reais/`
  (ignorado). Os testes usam dados sintéticos com nomes inventados («FULANO DE TAL»).
- **Dependências deste plano:**
  - `:core`: stdlib; nos testes, JUnit 4 e `kotlin-test`.
  - `:app`: Compose BOM (`ui`, `foundation`, `material3`, `ui-tooling-preview`), `activity-compose`,
    `lifecycle-runtime-compose`, `lifecycle-viewmodel-compose`, `navigation3-runtime`,
    `navigation3-ui`, `lifecycle-viewmodel-navigation3`, Hilt (`hilt-android`, `hilt-compiler`
    por KSP, `hilt-lifecycle-viewmodel-compose`), Room (`runtime`, `ktx`, `compiler` por KSP),
    `datastore-preferences`, `core-splashscreen`, `okhttp`, `kotlinx-serialization-json` (com o
    plugin), `kotlinx-coroutines-android`, `sh.calvin.reorderable`.
  - Testes do `:app`: JUnit 4, `kotlin-test`, Robolectric, `ui-test-junit4`, Roborazzi
    (`roborazzi`, `roborazzi-compose`, `roborazzi-junit-rule`), Turbine, `kotlinx-coroutines-test`,
    `mockwebserver`, `room-testing`, `androidx.test:core` e `hilt-android-testing`.
  - Mais nenhuma sem atualizar este plano.
- **Ecrãs:** cada um é um `XxxScreen` sem estado mais um `XxxViewModel` (`@HiltViewModel`), que
  expõe `StateFlow<XxxUiState>`, lido com `collectAsStateWithLifecycle()`. A lógica dos números
  fica no `:core`.
- **Movimento:** as molas vêm de `MaterialTheme.motionScheme` (expressive). Nunca se contorna a
  escala de animação do sistema.
- **Robolectric:** se ainda não suportar o SDK 37, pôr `sdk=36` em
  `app/src/test/resources/robolectric.properties`.
- **Capturas de ecrã:** cada tarefa de UI grava capturas com
  `./gradlew :app:recordRoborazziDebug` em `app/src/test/screenshots/`. Quem executa **abre e vê
  cada imagem** antes de dar a tarefa por feita (cortes, contraste, alinhamento, tema escuro e
  claro). As imagens ficam no repositório como referência.
- **Testes com BD:** `TestDatabase.create()` (Room `inMemoryDatabaseBuilder`, com
  `allowMainThreadQueries`) e `close()` no `@After`.
- **No fim de cada tarefa:** `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug` sem
  erros, commit e ledger.

## Pontos de atenção

1. **Reimportar o mesmo ficheiro, ficheiros sobrepostos ou linhas repetidas no mesmo ficheiro**
   → nada fica duplicado e o resumo diz quantos já existiam. (Tarefas 7, 10)
2. **Ficheiro errado** (não é `.xlsx`, é um `.xlsx` de outra coisa, só tem cabeçalho, nenhuma
   linha se lê, ou um zip enorme) → uma mensagem clara, nada gravado e a app não rebenta.
   (Tarefas 3, 7, 10, 13)
3. **Um movimento categorizado à mão nunca muda por regras**: nem com uma regra nova, nem ao
   editar ou apagar uma regra, nem ao reimportar. (Tarefa 11)
4. **Apagar uma categoria com movimentos e regras** → os movimentos ficam por classificar (ou
   apanham outra regra que bata) e nada aponta para uma categoria que já não existe. (Tarefas 9,
   15)
5. **Sem dados nenhuns, ou num mês sem movimentos** → o Início mostra um estado vazio com
   «Importar», e não zeros enganadores. (Tarefa 17)

---

### Tarefa 1: Projeto, build e formatação

**Ficheiros:**
- Criar `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`
  e o wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/*`).
- Criar `core/build.gradle.kts` e `app/build.gradle.kts`, mais
  `app/src/main/AndroidManifest.xml`.
- Criar `app/src/main/kotlin/pt/walintel/WalIntelApplication.kt` e `MainActivity.kt`.
- Criar `core/src/main/kotlin/pt/walintel/core/format/Format.kt`; teste em
  `core/src/test/kotlin/pt/walintel/core/format/FormatTest.kt`.

**Interfaces (produz):**
- `fun formatEuros(cents: Long, signed: Boolean = false): String`: ponto nos milhares, vírgula
  decimal e ` €` no fim. Com `signed`, os positivos levam `+`.
- `fun formatMonthYear(month: YearMonth): String`, ex. `"Dezembro 2026"`.
- `fun formatShortDay(date: LocalDate): String`, ex. `"29 nov"`.
- `fun formatRelativeDay(date: LocalDate, today: LocalDate): String`: `"Hoje"`, `"Ontem"`,
  `"qua, 25 nov"` e, noutro ano, `"qui, 14 ago 2025"`. Dias: `seg ter qua qui sex sáb dom`;
  meses: `jan fev mar abr mai jun jul ago set out nov dez`.
- `fun titleCase(s: String): String`: uma palavra de 1 letra fica em maiúscula; `de da do das dos
  e` ficam em minúsculas (exceto a primeira palavra); uma palavra sem vogais (`AEIOU`) fica em
  maiúsculas; as outras levam a primeira letra maiúscula e o resto minúsculo.
- `WalIntelApplication` (`@HiltAndroidApp`) e `MainActivity` (`@AndroidEntryPoint`, com
  `installSplashScreen()`, `enableEdgeToEdge()` e um `setContent` provisório).

- [ ] **Passo 1:** escrever os ficheiros Gradle com o catálogo de versões e confirmar as versões
  (ver «Restrições globais»). O wrapper copia-se de outro projeto Android local (`gradlew`,
  `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`), com o `distributionUrl` na versão do Gradle
  que o AGP 9.5 pede.
- [ ] **Passo 2:** copiar os extratos reais para `amostras_reais/`:
  `cp "<extrato do banco>.xlsx" amostras_reais/extrato-recente.xlsx` e
  `cp "<histórico>.xlsx" amostras_reais/historico.xlsx`. Confirmar com `git status`
  que nenhum dos dois aparece.
- [ ] **Passo 3: testes que falham.**

```kotlin
assertEquals("-1.234,56 €", formatEuros(-123456))
assertEquals("0,00 €", formatEuros(0))
assertEquals("-0,25 €", formatEuros(-25))
assertEquals("1.234.567,89 €", formatEuros(123456789))
assertEquals("+2.150,00 €", formatEuros(215000, signed = true))
assertEquals("-9,00 €", formatEuros(-900, signed = true))
assertEquals("Dezembro 2026", formatMonthYear(YearMonth.of(2026, 12)))
assertEquals("29 nov", formatShortDay(LocalDate.of(2026, 11, 29)))
val today = LocalDate.of(2026, 11, 29)
assertEquals("Hoje", formatRelativeDay(LocalDate.of(2026, 11, 29), today))
assertEquals("Ontem", formatRelativeDay(LocalDate.of(2026, 11, 28), today))
assertEquals("qua, 25 nov", formatRelativeDay(LocalDate.of(2026, 11, 25), today))
assertEquals("qui, 14 ago 2025", formatRelativeDay(LocalDate.of(2025, 8, 14), today))
assertEquals("Pingo Doce M", titleCase("PINGO DOCE M"))
assertEquals("CP Comboios", titleCase("CP COMBOIOS"))
assertEquals("Fulano de Tal", titleCase("FULANO DE TAL"))
assertEquals("LJ90210 Port", titleCase("LJ90210 PORT"))
```

- [ ] **Passo 4:** `./gradlew :core:test` → FALHA. Implementar e correr `./gradlew :core:test` →
  PASSA. `./gradlew :app:assembleDebug` compila.
- [ ] **Passo 5:** commit `build: projeto Kotlin (core + app) e formatação`.

### Tarefa 2: Sistema de design e casca da app

**Ficheiros:**
- Fontes em `app/src/main/res/font/`:
  - `inter.ttf` de `https://github.com/google/fonts/raw/main/ofl/inter/Inter%5Bopsz,wght%5D.ttf`;
  - `space_grotesk.ttf` de `https://github.com/google/fonts/raw/main/ofl/spacegrotesk/SpaceGrotesk%5Bwght%5D.ttf`;
  - `material_symbols_rounded.ttf` de `https://github.com/google/material-design-icons/raw/master/variablefont/MaterialSymbolsRounded%5BFILL,GRAD,opsz,wght%5D.ttf`;
  - as licenças em `app/src/main/assets/licencas/`.
- Criar `app/src/main/kotlin/pt/walintel/ui/theme/{Color.kt,Type.kt,Theme.kt}`,
  `ui/components/{Symbol.kt,AmountText.kt,CategoryAvatar.kt,Entrance.kt,PrimaryButton.kt,SectionCard.kt,EmptyState.kt,WalIntelNavBar.kt}`,
  `ui/navigation/{Routes.kt,WalIntelRoot.kt}` e `ui/catalog/DesignCatalog.kt`.
- Criar `res/values/strings.xml`, o ícone adaptativo com camada monocromática e o tema do
  ecrã de arranque.
- Testes em `app/src/test/kotlin/pt/walintel/ui/{DesignCatalogScreenshotTest.kt,ComponentsTest.kt,NavigationTest.kt}`.

**Interfaces (produz):**
- **`Color.kt`:**
  - `object WalPalette` com os valores do design. Escuro: `Background 0xFF0B0D12`,
    `Surface1 0xFF12151C`, `Surface2 0xFF191D26`, `Surface3 0xFF222734`, `Text 0xFFF2F4F8`,
    `TextMuted 0xFF9AA3B2`. Claro: `0xFFF5F6FA` / `0xFFFFFFFF` / `0xFFEEF0F5` / `0xFFE3E6EE`, texto
    `0xFF0E1116` / `0xFF5B6475`. Comuns: `BrandA 0xFF7C6CFF`, `BrandB 0xFF4FD1E8` e
    `val CategoryColors: List<Color>` (12). Entrou/Saiu/aviso: no escuro, `Income 0xFF34D399`,
    `Expense 0xFFF87171`, `Warning 0xFFFBBF24`; no claro, mais escuros para contrastar com o branco:
    `IncomeOnLight 0xFF059669`, `ExpenseOnLight 0xFFDC2626`, `WarningOnLight 0xFFB45309`.
  - `fun walDarkScheme(): ColorScheme` e `fun walLightScheme(): ColorScheme`.
  - `data class WalColors(val income: Color, val expense: Color, val warning: Color, val brand: Brush, val categories: List<Color>)`,
    com `LocalWalColors` e o acesso `WalTheme.colors`.
- **`Type.kt`:** `val WalTypography: Typography` (`display*`/`headline*`/`title*` em Space
  Grotesk, `body*`/`label*` em Inter) e `fun TextStyle.tabular(): TextStyle`
  (`fontFeatureSettings = "tnum"`).
- **`Theme.kt`:** `enum class ThemeMode { DARK, LIGHT, SYSTEM }` e
  `@Composable fun WalIntelTheme(mode: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit)`,
  com `MaterialExpressiveTheme(colorScheme, motionScheme = MotionScheme.expressive(), typography = WalTypography)`.
- **Componentes:**
  - `@Composable fun Symbol(name: String, modifier: Modifier = Modifier, filled: Boolean = false, tint: Color = LocalContentColor.current, size: Dp = 24.dp)`:
    a ligadura do Material Symbols Rounded, com `FILL` 0/1 em cross-fade.
  - `@Composable fun AmountText(cents: Long, style: TextStyle, modifier: Modifier = Modifier, signed: Boolean = false, color: Color = Color.Unspecified)`:
    o texto de `formatEuros` com `AnimatedContent` por carácter. Os dígitos sobem quando o valor
    aumenta e descem quando diminui, com a mola `fastSpatialSpec`.
  - `@Composable fun CategoryAvatar(icon: String?, color: Color?, modifier: Modifier = Modifier, size: Dp = 40.dp)`:
    o ícone sobre uma `MaterialShapes` (`Cookie9Sided`) na cor da categoria a 20% de opacidade,
    com o ícone na cor cheia. `null` → `help` cinzento.
  - `fun Modifier.entrance(index: Int): Modifier`: fade + 12 dp de slide, com atraso
    `min(index, 10) × 40 ms`.
  - `@Composable fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String? = null, enabled: Boolean = true)`:
    gradiente `brand`, brilho suave e escala 0,96 com mola ao carregar.
  - `@Composable fun SectionCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit)`.
  - `@Composable fun EmptyState(icon: String, title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null)`.
  - `data class NavItem(val icon: String, @StringRes val label: Int)` e
    `@Composable fun WalIntelNavBar(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit)`:
    barra flutuante em pílula (componentes de barra/toolbar flutuante do M3 Expressive), com o
    item selecionado preenchido e o indicador a deslizar.
- **Navegação:**
  - `Routes.kt`: `@Serializable data object HomeRoute : NavKey`, `TransactionsRoute`,
    `SettingsRoute`.
  - `WalIntelRoot.kt`: `@Composable fun WalIntelRoot()`, com o tema, um `Scaffold` com a
    `WalIntelNavBar` (Início, Movimentos) e o `NavDisplay` do Navigation 3.
    - Trocar de separador substitui o topo da pilha; não empilha.
    - O ⚙ empilha `SettingsRoute` e o voltar tem pré-visualização.
    - Nesta tarefa, os ecrãs são provisórios.
- **`DesignCatalog.kt`:** um `@Composable` que mostra tudo de cima (cores, tipografia,
  `AmountText`, 3 avatares, botão, estado vazio, barra), usado nas capturas.

- [ ] **Passo 1: testes que falham.**
  - `ComponentsTest`: `AmountText(cents = 116800)` mostra `"1.168,00 €"` depois de
    `waitForIdle()`, e com `cents = 0` mostra `"0,00 €"`. Na `WalIntelNavBar`, tocar no
    segundo item chama `onSelect(1)`. O `EmptyState` mostra o título, o texto e a ação.
  - `NavigationTest` (a `WalIntelRoot` inteira): começa no Início; tocar em «Movimentos» mostra o
    ecrã de Movimentos; ⚙ e depois voltar regressa ao Início.
  - `DesignCatalogScreenshotTest`: captura o `DesignCatalog` em escuro e claro.
- [ ] **Passo 2:** correr `./gradlew :app:testDebugUnitTest` → FALHA. Implementar e correr →
  PASSA. `./gradlew :app:recordRoborazziDebug`, depois **abrir e ver** as duas capturas e corrigir
  o que estiver mal.
- [ ] **Passo 3:** commit `feat(design): tema Expressive, componentes e navegação`.

### Tarefa 3: Leitor de `.xlsx`

**Ficheiros:** criar `core/src/main/kotlin/pt/walintel/core/xlsx/XlsxReader.kt` e
`core/src/testFixtures/kotlin/pt/walintel/core/testing/XlsxFixture.kt`; teste em
`core/src/test/kotlin/pt/walintel/core/xlsx/XlsxReaderTest.kt`.

**Interfaces (produz):**
- `class XlsxException(message: String) : Exception(message)`.
- `object XlsxReader { fun readFirstSheet(bytes: ByteArray): List<List<String?>> }`:
  - lê o zip com `ZipInputStream` e recusa mais de 20 MB descomprimidos;
  - a primeira folha vem de `xl/workbook.xml` + `xl/_rels/workbook.xml.rels`, ou
    `xl/worksheets/sheet1.xml` se não houver;
  - o XML lê-se com SAX (`javax.xml.parsers.SAXParserFactory`, que existe no JVM e no Android);
  - tipos de célula: `t="s"` (*shared strings*, incluindo *rich text*, que junta os `<r><t>`),
    `t="inlineStr"`, `t="str"`, `t="b"` e números (o texto de `<v>` tal como está);
  - a coluna vem da referência (`A`=0, `Z`=25, `AA`=26) e as células omitidas ficam `null`;
  - as linhas sem células ignoram-se;
  - lança `XlsxException` se não for um zip, se faltar a folha ou se passar o limite.
- `fun xlsxOf(rows: List<List<String?>>, inline: Boolean = false): ByteArray` (*test fixture*):
  um `.xlsx` mínimo e válido que omite as células `null`, tal como o ficheiro do banco.

- [ ] **Passo 1: testes que falham.**
  - `xlsxOf(listOf(listOf("Data Movimento","Descrição"), listOf("29/11/2026","COMPRA X 1/1")))`
    volta igual.
  - `listOf("a","b","c",null,null,"f")` volta com o tamanho 6 e `null` nos índices 3 e 4.
  - Com `inline = true`, o resultado é o mesmo.
  - Uma célula em `AA1` fica no índice 26 (montar o XML à mão no teste).
  - *Rich text* `<si><r><t>Des</t></r><r><t>crição</t></r></si>` → `"Descrição"`.
  - `"olá".toByteArray()` → `XlsxException`; um zip sem `xl/` → `XlsxException`; um zip com uma
    entrada de 25 MB de zeros → `XlsxException`.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA.
- [ ] **Passo 3:** commit `feat(core): leitor de xlsx sem dependências`.

### Tarefa 4: Interpretar o extrato (cabeçalho, datas, valores, chave)

**Ficheiros:** criar `core/src/main/kotlin/pt/walintel/core/text/Text.kt` e
`core/src/main/kotlin/pt/walintel/core/statement/Statement.kt`; testes em
`core/src/test/.../text/TextTest.kt` e `.../statement/StatementTest.kt`.

**Interfaces (produz):**
- `fun normalize(s: String): String`: maiúsculas, sem acentos (`Normalizer` NFD e sem marcas),
  espaços seguidos passam a um só, sem espaços nas pontas.
- `fun descriptionKey(s: String): String`: `s.uppercase()` e só `[A-Z0-9]`, **sem** dobrar
  acentos.
- `data class StatementRow(val bookingDate: LocalDate, val valueDate: LocalDate, val description: String, val amountCents: Long, val balanceAfterCents: Long, val ordererName: String?, val ordererAccount: String?, val beneficiaryName: String?, val descriptor1: String?, val descriptor2: String?, val reference: String?, val sheetRow: Int)`
  (`sheetRow` a começar em 1).
- `fun StatementRow.key(): String` =
  `"$bookingDate|$valueDate|${descriptionKey(description)}|$amountCents|$balanceAfterCents"`.
- `enum class InvalidReason { DATE, AMOUNT, BALANCE }` e
  `data class InvalidRow(val sheetRow: Int, val reason: InvalidReason, val raw: String)`.
- `data class ParsedStatement(val rows: List<StatementRow>, val invalid: List<InvalidRow>)` e
  `class UnknownFormatException : Exception()`.
- `fun parseStatement(sheet: List<List<String?>>): ParsedStatement`:
  - **Com cabeçalho:** se a primeira linha normalizada tem `DATA MOVIMENTO`, `DESCRICAO`,
    `VALOR` e `SALDO APOS MOVIMENTO`, as colunas mapeiam-se pelo nome (também `DATA VALOR`,
    `NOME DO ORDENANTE`, `NIB/IBAN/CONTA DO ORDENANTE`, `NOME DO BENEFICIARIO`, `DESCRITIVO1`,
    `DESCRITIVO2`, `REFERENCIA`).
  - **Sem cabeçalho:** se a 1.ª coluna da primeira linha é uma data e a 4.ª é um valor, usam-se
    as posições fixas 0–5, e 6–11 quando existirem.
  - Caso contrário, `UnknownFormatException`.
  - As linhas todas vazias ignoram-se. Uma data, valor ou saldo ilegível vai para `invalid`, com
    o texto original em `raw`. Sem `Data Valor`, usa-se a data do movimento.
- `fun parseAmountCents(s: String?): Long?`: se tiver `,` ou `€`, é formato português (tira `€`,
  espaços e U+00A0 e troca `,` por `.`); aí o `.` só vale como separador de milhares (grupos de 3
  algarismos, antes da vírgula) e, noutro sítio, o valor dá `null`. Se não, aceita um número cru
  com ponto decimal.
  Arredonda aos cêntimos com `BigDecimal` e `HALF_UP`; o que não se lê dá `null`.
- `fun parseDate(s: String?): LocalDate?`: `dd/MM/yyyy`, `yyyy-MM-dd` ou número de série do Excel
  (`1899-12-30` + dias); as datas impossíveis dão `null`.

- [ ] **Passo 1: testes que falham.**

```kotlin
assertEquals(-900L, parseAmountCents("-9,00 €"))
assertEquals(1234567L, parseAmountCents("12.345,67 €"))
assertEquals(215000L, parseAmountCents("2.150,00 €"))
assertEquals(-25L, parseAmountCents("-0,25 €"))
assertEquals(100000L, parseAmountCents("1.000 €"))
assertEquals(-123450L, parseAmountCents("-1234.5"))
assertNull(parseAmountCents("abc"))
assertEquals(LocalDate.of(2026, 11, 29), parseDate("29/11/2026"))
assertEquals(LocalDate.of(2026, 11, 29), parseDate("2026-11-29"))
assertEquals(LocalDate.of(2026, 11, 29), parseDate("46355"))
assertNull(parseDate("31/02/2026"))
assertEquals("DESCRICAO DO CAFE", normalize("  Descrição   do  Café "))
assertEquals(descriptionKey("IPS/R1-INÊS EXEMPLO"), descriptionKey("IPS/R1-IN?S EXEMPLO"))
```

  - **Formato de 12 colunas com cabeçalho** (o cabeçalho com acentos, como no banco, e também
    sem acentos): a linha `["29/11/2026","29/11/2026","COMPRA CONTINENTE BAIXA 123456/01","-32,00 €","1.168,00 €","Débito",null,…]`
    dá `amountCents -3200`, `balanceAfterCents 116800` e `sheetRow 2`.
  - **Formato antigo de 6 colunas sem cabeçalho:** a 1.ª linha já é um movimento e dá
    `sheetRow 1`.
  - Uma linha com o valor `"abc"` dá `InvalidRow(sheetRow, AMOUNT, "abc")` e as outras passam.
  - Só cabeçalho → `rows` e `invalid` vazias.
  - `listOf(listOf("Nome","Idade"), listOf("Ana","30"))` → `assertFailsWith<UnknownFormatException>`.
  - `key()` muda quando muda o saldo e não muda entre `IN?S` e `INÊS`.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA.
- [ ] **Passo 3:** commit `feat(core): interpretar o extrato (cabeçalho, datas, valores, chave)`.

### Tarefa 5: Interpretar a descrição

**Ficheiros:** criar `core/src/main/kotlin/pt/walintel/core/statement/Description.kt`; teste em
`core/src/test/.../statement/DescriptionTest.kt`.

**Interfaces (produz):**
- `enum class TransactionKind { PURCHASE, TRANSFER_IN, TRANSFER_OUT, SALARY, DIRECT_DEBIT, WITHDRAWAL, REFUND, FEE, OTHER }`
- `data class ParsedDescription(val kind: TransactionKind, val merchant: String, val counterparty: String?, val code: String?)`.
  `merchant` vem sempre normalizado (é sobre ele que as regras batem). `counterparty` mantém o
  texto original, sem espaços nas pontas.
- `fun parseDescription(description: String, amountCents: Long): ParsedDescription`, aplicada
  sobre `normalize(description)` e por esta ordem:
  1. `^COMPRA (.+?) (\d+/\d+)$` → `PURCHASE`, merchant = grupo 1 e code = grupo 2. Sem código,
     `^COMPRA (.+)$`.
  2. `^IPS/R\w*-(.+)$` → `TRANSFER_IN` se `amountCents > 0`, `TRANSFER_OUT` se não;
     counterparty = grupo 1 do texto original.
  3. `^TRF IMEDIATA (.+)$` e `^(TRF|TRANSF|TRANSFERENCIA|SEPA)\b[ \-./]*(.*)$` → o sentido vem
     do sinal; a counterparty é o resto (`null` se vier vazio).
  4. `^ORDENADOS? *-? *(.*)$` → `SALARY`, counterparty = a empresa.
  5. `^DD-` → `DIRECT_DEBIT`; a counterparty é o último segmento separado por `-` que tenha uma
     letra.
  6. `^LEVANT` → `WITHDRAWAL`. `^DEV\b` → `REFUND` (merchant = o resto, sem o código).
     `^COM(ISSAO)?\b` → `FEE`.
  7. O resto → `OTHER`, com merchant = a descrição normalizada.

  Quando há counterparty, o merchant é `normalize(counterparty)`, para as regras de lojas
  apanharem também transferências (`IPS/…-Betclic` → `BETCLIC`).

- [ ] **Passo 1: testes que falham**, parametrizados `(descrição, valor) → (kind, merchant, counterparty, code)`:

```kotlin
("COMPRA PADARIA AURORA  123456/01", -900) → (PURCHASE, "PADARIA AURORA", null, "123456/01")
("COMPRA UBER    TRIP 123456/01", -720) → (PURCHASE, "UBER TRIP", null, "123456/01")
("COMPRA BAR   DO CAIS 123456/01", -500) → (PURCHASE, "BAR DO CAIS", null, "123456/01")
("COMPRA MBWAY   TEATRO 654321/02", -700) → (PURCHASE, "MBWAY TEATRO", null, "654321/02")
("IPS/R1000000001-FULANO DE TAL", 5000) → (TRANSFER_IN, "FULANO DE TAL", "FULANO DE TAL", null)
("IPS/R1000000002-Betclic", 1200)       → (TRANSFER_IN, "BETCLIC", "Betclic", null)
("Trf imediata FULANA SILVA", -1000)    → (TRANSFER_OUT, "FULANA SILVA", "FULANA SILVA", null)
("ORDENADOS   -EMPRESA - SERV", 215000) → (SALARY, "EMPRESA - SERV", "EMPRESA - SERV", null)
("DD-00012345678-Clube Vila", -1500)    → (DIRECT_DEBIT, "CLUBE VILA", "Clube Vila", null)
("DD-1234567-00-CA", -2450)             → (DIRECT_DEBIT, "CA", "CA", null)
("LEVANT ATM 123", -2000)               → kind WITHDRAWAL
("DEV ZARA 123456/01", 3450)            → (REFUND, "ZARA", null, "123456/01")
("Comissão manutenção", -500)           → kind FEE
("MB PAGAMENTO SERV", -3000)            → (OTHER, "MB PAGAMENTO SERV", null, null)
```

- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA.
- [ ] **Passo 3:** commit `feat(core): tipo, comerciante e contraparte a partir da descrição`.

### Tarefa 6: Motor de regras e categorias e regras de origem

**Ficheiros:** criar `core/src/main/kotlin/pt/walintel/core/rules/{Rules.kt,Defaults.kt}`; testes em
`core/src/test/.../rules/{RulesTest.kt,DefaultsTest.kt}`.

**Interfaces (produz):**
- `enum class CategoryType { EXPENSE, INCOME, NEUTRAL }`,
  `enum class RuleField { MERCHANT, COUNTERPARTY, DESCRIPTION }` e
  `enum class RuleOrigin { DEFAULT, LEARNED, MANUAL }`.
- `const val PRIORITY_LEARNED = 10` e `const val PRIORITY_DEFAULT = 100`.
- `data class RuleSpec(val id: Long, val text: String, val field: RuleField, val kind: TransactionKind?, val categoryId: Long, val priority: Int)`.
- `fun categoryFor(parsed: ParsedDescription, normalizedDescription: String, rules: List<RuleSpec>): Long?`:
  - ordem: `priority` asc, depois `text.length` desc, depois `id` asc;
  - a primeira que bate ganha;
  - bater = o campo (`merchant`, `normalize(counterparty ?: "")` ou `normalizedDescription`)
    conter `text` a começar no início de uma palavra (no índice 0 ou depois de um carácter que não
    seja letra nem algarismo; não basta `contains`) e, se a regra tiver `kind`, o `kind` igual;
  - `text ""` só bate com `kind` definido.
- `data class RuleSuggestion(val text: String, val field: RuleField)` e
  `fun suggestRule(parsed: ParsedDescription): RuleSuggestion?`:
  - `PURCHASE`, `DIRECT_DEBIT`, `REFUND` e `OTHER` → `(merchant, MERCHANT)`;
  - transferências com counterparty → `(normalize(counterparty), COUNTERPARTY)`;
  - `SALARY`, `WITHDRAWAL` e `FEE` → `null`.
- `data class DefaultCategory(val key: String, val name: String, val icon: String, val colorIndex: Int, val type: CategoryType, val isBetting: Boolean = false)`
  e `val defaultCategories: List<DefaultCategory>`: as do design, pela ordem, com os ícones de lá
  e `colorIndex` = a posição módulo 12. `Apostas` leva `isBetting = true`.
- `data class DefaultRule(val text: String, val categoryKey: String, val kind: TransactionKind? = null)`
  e `val defaultRules: List<DefaultRule>`, com o campo `MERCHANT` e `PRIORITY_DEFAULT`:
  - Supermercado: `CONTINENTE`, `PINGO DOCE`, `LIDL`, `ALDI`, `MINIPRECO`, `INTERMARCHE`, `AUCHAN`, `MERCADONA`, `LECLERC`, `SPAR`, `MEU SUPER`
  - Refeições: `UBER EATS`, `GLOVO`, `BOLT FOOD`, `MCDONALDS`, `BURGER KING`, `TELEPIZZA`, `PIZZA HUT`, `KFC`, `PIZZARIA`, `RESTAURANTE`, `TABERNA`, `CHURRASQUEIRA`, `SUSHI`, `PORTUGALIA`
  - Transportes: `UBER TRIP`, `UBER RIDES`, `BOLT`, `CP COMBOIOS`, `METRO`, `CARRIS`, `FERTAGUS`, `GALP`, `REPSOL`, `PRIO`, `CEPSA`, `VIA VERDE`, `BRISA`, `EMEL`
  - Roupa e ténis: `ZARA`, `PULL`, `BERSHKA`, `STRADIVARIUS`, `MASSIMO DUTTI`, `H&M`, `PRIMARK`, `ADIDAS`, `NIKE`, `FOOT LOCKER`, `FOOTDISTR`, `SPORT ZONE`, `SNIPES`, `JD SPORTS`, `DECATHLON`, `TIFOSSI`
  - Subscrições: `NETFLIX`, `SPOTIFY`, `DAZN`, `HBO`, `DISNEY`, `PRIME VIDEO`, `APPLE.COM`, `YOUTUBE`, `CLAUDE`, `OPENAI`
  - Apostas: `BETCLIC`, `BETANO`, `PLACARD`, `SOLVERDE`, `ESC ONLINE`, `LEBULL`, `BETWAY`, `BWIN`, `NOSSAAPOSTA`
  - Futebol: `BILHETIC`, `BENFICA`, `SPORTING`, `ESTADIO`
  - Jogos e tecnologia: `PCDIGA`, `PCCOMPONENTES`, `WORTEN`, `FNAC`, `MEDIA MARKT`, `RADIO POPULA`, `GLOBALDATA`, `KAIZEN`, `INSTANT GAM`, `STEAM`, `PLAYSTATION`, `NINTENDO`, `MICROSOFT`, `BLIZZARD`, `KINGUIN`, `EPIC GAMES`, `TEK4LIF`
  - Lazer e saídas: `CINEMA`, `CINE`, `UCI`, `TICKETLINE`, `BLUETICKET`
  - Saúde: `FARMACIA`, `WELLS`, `CLINICA`, `HOSPITAL`
  - Casa e contas: `IKEA`, `LEROY MERLIN`, `VODAFONE`, `EDP`, `ENDESA`, `GOLDENERGY`, `EPAL`
  - Viagens: `RYANAIR`, `EASYJET`, `VUELING`, `BOOKING`, `AIRBNB`, `HOTEL`, `NH COLLECTIO`
  - Por tipo (`text ""`): `SALARY` → Ordenado; `WITHDRAWAL` → Dinheiro levantado;
    `FEE` → Banco e comissões.

- [ ] **Passo 1: testes que falham.**
  - Com `UBER` → Transportes e `UBER EATS` → Refeições (ambas com prioridade 100), `UBER EATS`
    dá Refeições.
  - Uma regra `UBER` com prioridade 10 → Transportes ganha a `UBER EATS` com 100 (a prioridade
    vem antes do comprimento).
  - `text ""` + `SALARY` apanha `ORDENADOS -X` e não apanha uma compra.
  - O campo `COUNTERPARTY` bate em `IPS/…-Betclic`.
  - Sem nenhuma que bata → `null`.
  - `suggestRule`: `COMPRA UBER    TRIP 1/1` → `("UBER TRIP", MERCHANT)`; `IPS/R1-FULANO` →
    `("FULANO", COUNTERPARTY)`; `ORDENADOS -X` → `null`.
  - Todas as `defaultRules` apontam para uma `key` que existe em `defaultCategories`, e as keys
    são únicas.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA.
- [ ] **Passo 3:** commit `feat(core): motor de regras e categorias de origem`.

### Tarefa 7: Ordem no dia e planeamento da importação

**Ficheiros:** criar `core/src/main/kotlin/pt/walintel/core/importing/{DayOrder.kt,ImportPlan.kt}`;
testes em `core/src/test/.../importing/{DayOrderTest.kt,ImportPlanTest.kt}`.

**Interfaces:**
- Consome: `XlsxReader` (T3), `parseStatement` e `key` (T4), `parseDescription` (T5),
  `categoryFor` e `RuleSpec` (T6).
- Produz:
  - `fun <T> orderWithinDay(items: List<T>, amount: (T) -> Long, balanceAfter: (T) -> Long, recency: (T) -> Int): List<T>`:
    devolve do mais antigo para o mais recente. Encadeia pela regra
    `balanceAfter(seguinte) == balanceAfter(atual) + amount(seguinte)`, a começar no único cujo
    `balanceAfter − amount` não é o saldo após de nenhum outro. Se a cadeia não for única ou não
    cobrir todos, ordena por `recency` asc.
  - `enum class ImportError { NOT_XLSX, UNKNOWN_FORMAT, EMPTY, NOTHING_READABLE }` e
    `class ImportException(val error: ImportError) : Exception()`.
  - `fun readStatement(bytes: ByteArray): ParsedStatement`:
    - `XlsxException` → `NOT_XLSX` e `UnknownFormatException` → `UNKNOWN_FORMAT`;
    - sem linhas nem inválidas → `EMPTY`;
    - só inválidas → `NOTHING_READABLE`.
  - `data class PlannedTransaction(val row: StatementRow, val key: String, val parsed: ParsedDescription, val categoryId: Long?)`
  - `data class ImportPlan(val newRows: List<PlannedTransaction>, val duplicates: Int, val invalid: List<InvalidRow>) { val categorized: Int }`
  - `fun planImport(statement: ParsedStatement, existingKeys: Set<String>, rules: List<RuleSpec>): ImportPlan`:
    descarta as repetidas dentro do ficheiro e as que estão em `existingKeys` (ambas contam em
    `duplicates`), interpreta a descrição e aplica as regras.

**Dados dos testes** (cabeçalho de 12 colunas, por `xlsxOf`):
- `r1 = 29/11/2026 "COMPRA CONTINENTE BAIXA 123456/01" "-32,00 €" "1.168,00 €"`
- `r2 = 28/11/2026 "IPS/R123-FULANO DE TAL" "50,00 €" "1.200,00 €"`
- `r3 = 28/11/2026 "COMPRA UBER    EATS 123456/01" "-30,00 €" "1.150,00 €"`

- [ ] **Passo 1: testes que falham.**
  - **`orderWithinDay`:** `[r2, r3]`, em qualquer ordem, → `[r3, r2]`. Dois iguais sem cadeia →
    ordenados por `recency`.
  - **`planImport` de `[r1, r2, r3]` com as regras de origem** → 3 novas e `categorized 2`
    (Continente → Supermercado, Uber Eats → Refeições).
  - `[r1, r1, r2]` → 2 novas e `duplicates 1`.
  - Com `existingKeys = {r1.key()}` → 2 novas e `duplicates 1`.
  - `IPS/R9-IN?S EXEMPLO` (6 colunas, sem cabeçalho) e `IPS/R9-INÊS EXEMPLO` (12 colunas), com as
    mesmas datas, valor e saldo, têm a mesma `key`.
  - Uma linha com o valor `"abc"` fica em `invalid` e as outras planeiam-se.
  - **`readStatement`:** `"olá"` → `NOT_XLSX`; uma folha `Nome/Idade` → `UNKNOWN_FORMAT`; só o
    cabeçalho → `EMPTY`; duas linhas com o valor ilegível → `NOTHING_READABLE`.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA.
- [ ] **Passo 3:** commit `feat(core): ordem no dia e planeamento da importação`.

### Tarefa 8: Resumo do mês

**Ficheiros:** criar `core/src/main/kotlin/pt/walintel/core/summary/MonthSummary.kt`; teste em
`core/src/test/.../summary/MonthSummaryTest.kt`.

**Interfaces (produz):**
- `data class SummaryItem(val amountCents: Long, val categoryId: Long?, val categoryType: CategoryType?)`
- `data class CategoryTotal(val categoryId: Long?, val totalCents: Long, val count: Int)`
  (`null` = por classificar).
- `data class MonthSummary(val inCents: Long, val outCents: Long, val expenses: List<CategoryTotal>, val income: List<CategoryTotal>, val uncategorized: Int) { val savedCents: Long; val savingsRate: Double? }`
- `fun summarizeMonth(items: List<SummaryItem>): MonthSummary`:
  - **`EXPENSE`:** os débitos somam ao total da categoria e os créditos abatem; o total entra em
    `outCents`.
  - **`INCOME`:** os créditos somam e os débitos abatem; o total entra em `inCents`.
  - **`NEUTRAL`:** fica de fora.
  - **Sem categoria:** um débito vai para `outCents` e um crédito para `inCents`, cada um num
    `CategoryTotal(null, …)`, e todos contam em `uncategorized`.
  - As listas vêm ordenadas por `totalCents` desc. `savingsRate = saved / in` e é `null` com
    `in == 0`.

- [ ] **Passo 1: testes que falham.**
  - Com Ordenado (INCOME) +215000, Supermercado −32000, Refeições −8000 e +5000, Transferências
    próprias (NEUTRAL) −50000, e sem categoria −1500 e +2000:
    - `inCents 217000`, `outCents 36500`, `savedCents 180500`;
    - `savingsRate` ≈ 0,8318 (±0,0001);
    - `expenses` = [Supermercado 32000 (count 1), Refeições 3000 (count 2), null 1500];
    - `income` = [Ordenado 215000, null 2000];
    - `uncategorized 2`.
  - Um débito de −10000 em Ordenado → `inCents` desce 10000.
  - Sem entradas → `savingsRate` é `null`.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA.
- [ ] **Passo 3:** commit `feat(core): resumo do mês (entrou, saiu, sobrou, por categoria)`.

### Tarefa 9: Base de dados, repositórios e dados de origem

**Ficheiros:**
- Criar `app/src/main/kotlin/pt/walintel/data/db/{WalIntelDatabase.kt,Entities.kt,Daos.kt,Converters.kt}`,
  `data/{TransactionRepository.kt,CategoryRepository.kt,RuleRepository.kt,SettingsRepository.kt,DatabaseSeeder.kt}`
  e `di/DataModule.kt`.
- O esquema exporta-se para `app/schemas/`.
- Testes em `app/src/test/kotlin/pt/walintel/data/{TestDatabase.kt,RepositoriesTest.kt,SeederTest.kt,SettingsRepositoryTest.kt}`.

**Interfaces:**
- Consome: os enums e as *defaults* do `:core` (T5, T6).
- Produz:
  - **Entidades** (os enums guardam-se pelo nome; `LocalDate` ↔ `epochDay`):
    - `CategoryEntity(id, name, icon, colorIndex, type: CategoryType, sortOrder, isBetting, archived)`
    - `RuleEntity(id, text, field: RuleField, kind: TransactionKind?, categoryId → Category ON DELETE CASCADE, priority, origin: RuleOrigin, createdAt: Long)`
    - `ImportEntity(id, fileName, importedAt: Long, read, added, duplicates, invalid, fromDate?, toDate?)`
    - `TransactionEntity`, com:
      - `id`, `bookingDate`, `valueDate`, `description`, `amountCents`, `balanceAfterCents`;
      - `kind`, `merchant`, `counterparty?`, `code?`;
      - `categoryId?` (`ON DELETE SET NULL`), `categoryManual` e `note?`;
      - `ordererName?`, `ordererAccount?`, `beneficiaryName?`, `descriptor1?`, `descriptor2?`,
        `reference?`;
      - `key` **unique**, `orderInDay`, `importId` e `searchText` (`normalize` da descrição, da
        contraparte e da nota).
    - Índices em `(bookingDate, orderInDay)` e em `categoryId`.
  - **`WalIntelDatabase`**: versão 1, com `exportSchema = true`.
  - **`data class TransactionFilter(val text: String = "", val categoryId: Long? = null, val uncategorizedOnly: Boolean = false, val month: YearMonth? = null, val direction: Direction? = null)`**,
    com `enum class Direction { IN, OUT }`. É `@Serializable` (o `month` com um
    `YearMonthSerializer` que grava `"2026-11"`), porque viaja dentro do `TransactionsRoute`.
  - **`data class TransactionWithCategory(val transaction: TransactionEntity, val category: CategoryEntity?)`**.
  - **`TransactionRepository`:**
    - `observe(filter): Flow<List<TransactionWithCategory>>`, ordenado por
      `bookingDate desc, orderInDay desc`; o texto compara-se com
      `searchText LIKE '%' || normalize(text) || '%'`;
    - `observeMonth(month: YearMonth)`, `observeLatest(): Flow<TransactionEntity?>`,
      `observeUncategorizedCount(): Flow<Int>` e `observeMonthsWithData(): Flow<List<YearMonth>>`;
    - `suspend setCategory(id: Long, categoryId: Long?, manual: Boolean)` e
      `suspend setNote(id: Long, note: String?)` (atualiza também `searchText`).
  - **`CategoryRepository`:**
    - `observeAll(includeArchived = false)`, `create(...)`, `update(...)` e `reorder(ids: List<Long>)`;
    - `delete(id)`: põe os movimentos com `categoryManual = false`; as regras vão por cascata e
      os movimentos ficam com `null` por `SET NULL`;
    - `usage(id): CategoryUsage(transactions: Int, rules: Int)`.
  - **`RuleRepository`:** `observeAll(): Flow<List<RuleWithCategory>>`, `create(...)`,
    `update(...)`, `delete(id)` e `suspend specs(): List<RuleSpec>`.
  - **`SettingsRepository`** (DataStore): `themeMode: Flow<ThemeMode>` (por omissão `DARK`),
    `setThemeMode(...)`, `lastUpdateCheck: Flow<Long?>`, `setLastUpdateCheck(...)`,
    `notifiedVersion: Flow<String?>` e `setNotifiedVersion(...)`.
  - **`DatabaseSeeder.seedIfEmpty()`:** cria as categorias e as regras de origem quando não há
    categorias nenhumas. Corre no arranque da app.

- [ ] **Passo 1: testes que falham** (Robolectric e Room em memória):
  - inserir dois movimentos com a mesma `key` (`OnConflictStrategy.IGNORE`) → fica 1;
  - `observe(TransactionFilter(text = "pingo"))` encontra `PINGO DOCE M`;
  - `uncategorizedOnly` só devolve os que não têm categoria;
  - `observeLatest` com dois movimentos no mesmo dia (`orderInDay` 0 e 1) dá o 1;
  - `delete(categoria)` → os seus movimentos ficam com `categoryId null` e
    `categoryManual false`, e as suas regras desaparecem;
  - `seedIfEmpty()` duas vezes → as mesmas contagens que uma vez;
  - `SettingsRepository` grava e lê `LIGHT` (DataStore numa pasta temporária).
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA. Confirmar que
  `app/schemas/pt.walintel.data.db.WalIntelDatabase/1.json` foi gerado.
- [ ] **Passo 3:** commit `feat(dados): Room, repositórios, DataStore e dados de origem`.

### Tarefa 10: Importador

**Ficheiros:** criar `app/src/main/kotlin/pt/walintel/importing/StatementImporter.kt`; testes em
`app/src/test/kotlin/pt/walintel/importing/{StatementImporterTest.kt,RealSamplesTest.kt}`.

**Interfaces:**
- Consome: `readStatement`, `planImport` e `orderWithinDay` (T7); a BD e os repositórios (T9).
- Produz:
  - `data class ImportResult(val importId: Long, val read: Int, val added: Int, val duplicates: Int, val categorized: Int, val invalid: List<InvalidRow>, val from: LocalDate?, val to: LocalDate?) { val uncategorized: Int get() = added - categorized }`
  - `class StatementImporter @Inject constructor(...) { suspend fun import(bytes: ByteArray, fileName: String): ImportResult }`.
    Lança `ImportException` e, nesse caso, não grava nada. Corre em `Dispatchers.IO`.
  - Passos:
    1. `readStatement`;
    2. ler as `key` existentes entre a data mínima e a máxima do ficheiro;
    3. `planImport`;
    4. numa `withTransaction`: gravar a `ImportEntity` e os movimentos e, para cada dia tocado,
       recalcular o `orderInDay` de **todos** os movimentos desse dia com `orderWithinDay`
       (`recency = -sheetRow`; os que já existiam mantêm a ordem relativa).

- [ ] **Passo 1: testes que falham** (com `r0`–`r3` da T7, `r0 = 30/11/2026 "COMPRA LIDL X 1/1" "-10,00 €" "1.158,00 €"`):
  - importar `[r1, r2, r3]` → `added 3`, `categorized 2`, `uncategorized 1`, `from 28/11`,
    `to 29/11`, e o último movimento tem `balanceAfterCents 116800`;
  - **o mesmo ficheiro outra vez** → `added 0`, `duplicates 3`, e a BD continua com 3;
  - **sobreposição:** `[r1, r2, r3]` e depois `[r0, r1]` → a segunda dá `added 1` e
    `duplicates 1`;
  - **mesmo dia em ficheiros diferentes:** `[r2]` e depois `[r3]` → o último movimento é r2
    (120000). Com a ordem inversa das importações, também r2;
  - **cada `ImportError`** → `ImportException` com esse erro e nenhuma `ImportEntity` gravada;
  - **`RealSamplesTest`** (`assumeTrue` de que `../amostras_reais` existe), para cada `*.xlsx`:
    importa com `invalid` vazia e `added > 0`; reimportar dá `added 0`; percorrendo os movimentos
    por `(bookingDate, orderInDay)`, a cadeia de saldos fecha em ≥ 99% dos pares. O teste não
    escreve nenhum valor real no código.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA.
- [ ] **Passo 3:** commit `feat(importar): importar o extrato sem duplicados e com ordem no dia`.

### Tarefa 11: Aprender regras ao categorizar

**Ficheiros:** criar `app/src/main/kotlin/pt/walintel/categorizing/RuleLearner.kt`; teste em
`app/src/test/kotlin/pt/walintel/categorizing/RuleLearnerTest.kt`.

**Interfaces:**
- Consome: `suggestRule` e `categoryFor` (T6); os repositórios (T9).
- Produz (`class RuleLearner @Inject constructor(...)`):
  - `fun suggestion(tx: TransactionEntity): RuleSuggestion?`, a partir do `kind`, do `merchant`
    e da `counterparty` guardados.
  - `suspend fun countSimilar(s: RuleSuggestion, excludeId: Long? = null): Int`: conta os
    movimentos **não manuais** cujo campo contém o texto.
  - `suspend fun reapplyRules(): Int`: recalcula a categoria de todos os movimentos **não
    manuais** e devolve quantos mudaram.
  - `suspend fun categorize(txId: Long, categoryId: Long, rule: RuleSuggestion?): Int`: põe o
    movimento manual nessa categoria. Com `rule`, cria-a (`LEARNED`, `PRIORITY_LEARNED`) e chama
    `reapplyRules()`. Devolve quantos outros mudaram.
  - `suspend fun resetToAutomatic(txId: Long)`: `categoryManual = false` e reaplica as regras.

- [ ] **Passo 1: testes que falham.**
  - Três `PADARIA AURORA` (um deles manual noutra categoria) →
    `categorize(m1, Supermercado, RuleSuggestion("PADARIA AURORA", MERCHANT))` devolve 1. m1 e o não
    manual ficam em Supermercado; o manual fica onde estava.
  - Com `rule = null`, só m1 muda e nenhuma regra é criada.
  - Apagar a regra aprendida e `reapplyRules()` → o não manual volta a `null`; m1 (manual)
    mantém-se.
  - Editar a regra aprendida para outra categoria e `reapplyRules()` → o não manual muda e o
    manual não.
  - Uma regra aprendida `UBER` → Lazer sobrepõe-se à de origem `UBER TRIP` → Transportes.
  - `resetToAutomatic` num manual cujo merchant bate numa regra → fica na categoria da regra e
    `categoryManual false`.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA.
- [ ] **Passo 3:** commit `feat(categorizar): aprender regras ao categorizar e reaplicar`.

### Tarefa 12: Receber ficheiros (Abrir com, Partilhar) e escolher um ficheiro

**Ficheiros:** criar `app/src/main/kotlin/pt/walintel/platform/{IncomingFiles.kt,FilePicker.kt}`;
modificar `MainActivity.kt` e `AndroidManifest.xml`; teste em
`app/src/test/kotlin/pt/walintel/platform/IncomingFilesTest.kt`.

**Interfaces (produz):**
- `data class IncomingFile(val name: String, val bytes: ByteArray)` e
  `@Singleton class IncomingFiles @Inject constructor() { val files: SharedFlow<IncomingFile>; fun offer(file: IncomingFile) }`
  (`replay = 1`, para o ficheiro de um arranque a frio não se perder; quem o consome chama
  `resetReplayCache()`).
- `MainActivity` trata `ACTION_VIEW` (`data`) e `ACTION_SEND` (`EXTRA_STREAM`) no `onCreate` e no
  `onNewIntent`. Lê os bytes pelo `contentResolver` (máximo 20 MB) num `lifecycleScope` em
  `Dispatchers.IO`. O nome vem de `OpenableColumns.DISPLAY_NAME`, e sem nome é `extrato.xlsx`.
- Manifesto: dois `intent-filter` na `MainActivity` (`VIEW` com `scheme content`, e `SEND`),
  `category DEFAULT` e os `mimeType`
  `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` e
  `application/vnd.ms-excel` (este último entra para o `.xls` dar a mensagem clara);
  `launchMode="singleTop"`.
- `@Composable fun rememberXlsxPicker(onPicked: (IncomingFile) -> Unit): () -> Unit`, com
  `ActivityResultContracts.OpenDocument` e os MIME xlsx, `application/vnd.ms-excel` e
  `application/octet-stream`.

- [ ] **Passo 1: teste que falha** (Robolectric): com
  `shadowOf(contentResolver).registerInputStream(uri, bytes)`, lançar a `MainActivity` com um
  `ACTION_VIEW` desse `uri` → `IncomingFiles.files` emite com os bytes certos. O mesmo com
  `ACTION_SEND` e `EXTRA_STREAM`.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA. `./gradlew :app:assembleDebug`
  compila.
- [ ] **Passo 3:** commit `feat(plataforma): receber o Excel por «Abrir com» e «Partilhar»`.

### Tarefa 13: O fluxo de importar

**Ficheiros:** criar `app/src/main/kotlin/pt/walintel/ui/importing/{ImportViewModel.kt,ImportSheet.kt}`;
modificar `WalIntelRoot.kt` (recolhe `IncomingFiles` e abre a folha) e `strings.xml`; testes em
`app/src/test/kotlin/pt/walintel/ui/importing/{ImportViewModelTest.kt,ImportSheetTest.kt,ImportSheetScreenshotTest.kt}`.

**Interfaces:**
- Consome: `StatementImporter` e `ImportResult` (T10), `ImportException`/`ImportError` (T7),
  `IncomingFiles` e `rememberXlsxPicker` (T12).
- Produz:
  - `sealed interface ImportUiState { data object Idle; data object Reading; data class Done(val result: ImportResult); data class Failed(val error: ImportError) }`
  - `@HiltViewModel class ImportViewModel { val state: StateFlow<ImportUiState>; fun import(file: IncomingFile); fun dismiss() }`
  - `@Composable fun ImportSheet(state: ImportUiState, onClassify: () -> Unit, onPickAnother: () -> Unit, onDismiss: () -> Unit)`:
    - uma `ModalBottomSheet`;
    - em `Reading`, o `LoadingIndicator` do Expressive (formas que se transformam) e
      `"A ler o extrato…"`;
    - em `Done`, os números com contagem animada e as linhas com `Modifier.entrance`.
- **Textos** (`strings.xml`; os `<plurals>` com `one` e `other`):
  - `"%d movimento novo"` / `"%d movimentos novos"`
  - `"%d já tinhas"` (só com > 0)
  - `"%d linha não lida"` / `"%d linhas não lidas"`, expansível com
    `"Linha %1$d: %2$s ilegível: \"%3$s\""` (`data`/`valor`/`saldo`)
  - `"%d categorizado sozinho"` / `"%d categorizados sozinhos"`
  - `"%d por classificar"`
  - os botões `"Classificar agora"` (com > 0 por classificar) e `"Feito"`
  - os erros:
    - `NOT_XLSX` → `"Não consegui ler este ficheiro. Tem de ser o Excel (.xlsx) que exportas do banco."`
    - `UNKNOWN_FORMAT` → `"Este ficheiro não parece um extrato do banco: não encontrei as colunas de data, descrição, valor e saldo."`
    - `EMPTY` → `"O ficheiro não tem movimentos."`
    - `NOTHING_READABLE` → `"Não consegui ler nenhum movimento deste ficheiro."`
    - com o botão `"Escolher outro ficheiro"`
- «Classificar agora» navega para `TransactionsRoute(filter = TransactionFilter(uncategorizedOnly = true))`.
  Nesta tarefa, o `TransactionsRoute` passa a ter o parâmetro `filter`.

- [ ] **Passo 1: testes que falham.**
  - `ImportViewModelTest` (importador falso, Turbine): `Idle` → `Reading` → `Done`; com
    `ImportException(EMPTY)` → `Failed(EMPTY)`.
  - `ImportSheetTest`:
    - com `Done(ImportResult(added = 12, duplicates = 3, categorized = 9, invalid = listOf(InvalidRow(7, AMOUNT, "abc")), …))`,
      aparecem `"12 movimentos novos"`, `"3 já tinhas"`, `"1 linha não lida"` e
      `"3 por classificar"`, e tocar em «Classificar agora» chama `onClassify`;
    - com `added = 1, duplicates = 0, categorized = 1` → `"1 movimento novo"`, sem «já tinhas» e
      com «Feito»;
    - com `Failed(EMPTY)` → a mensagem e «Escolher outro ficheiro».
  - Capturas de `Reading`, `Done` e `Failed` (em escuro), para abrir e ver.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA. Gravar e ver as capturas.
- [ ] **Passo 3:** commit `feat(ui): fluxo de importar com resumo animado`.

### Tarefa 14: Movimentos (lista, pesquisa e filtros)

**Ficheiros:** criar `app/src/main/kotlin/pt/walintel/ui/transactions/{TransactionsViewModel.kt,TransactionsScreen.kt,TransactionRow.kt,Grouping.kt,DisplayName.kt}`;
ligar ao `TransactionsRoute`; testes em
`app/src/test/kotlin/pt/walintel/ui/transactions/{GroupingTest.kt,TransactionsViewModelTest.kt,TransactionsScreenTest.kt,TransactionsScreenshotTest.kt}`.

**Interfaces:**
- Consome: `TransactionRepository`, `TransactionFilter` e `CategoryRepository` (T9);
  `formatRelativeDay` e `titleCase` (T1); `CategoryAvatar`, `AmountText` e `entrance` (T2).
- Produz:
  - `fun displayName(tx: TransactionEntity): String`: nas transferências e no ordenado com
    contraparte, é `titleCase(normalize(counterparty))`; nos outros, `titleCase(merchant)`.
  - `data class DayGroup(val day: LocalDate, val items: List<TransactionWithCategory>, val totalCents: Long)`
    e `fun groupByDay(items: List<TransactionWithCategory>): List<DayGroup>`, que mantém a ordem.
  - `@HiltViewModel class TransactionsViewModel`:
    - `val state: StateFlow<TransactionsUiState>`, com
      `TransactionsUiState(groups, filter, uncategorizedCount, months, categories)`;
    - `fun setQuery(q: String)`, com `debounce(250)` antes de filtrar;
    - `fun toggleUncategorized()`, `fun setCategory(id: Long?)`, `fun setMonth(m: YearMonth?)` e
      `fun setDirection(d: Direction?)`;
    - recebe o filtro inicial pela rota.
  - `TransactionsScreen`:
    - uma `SearchBar` no topo;
    - os `FilterChip`: `"Por classificar (%d)"`, «Categoria» (uma folha com as categorias), «Mês»
      (só os meses com dados), «Entradas» e «Saídas»;
    - uma `LazyColumn` com `stickyHeader` por dia (`formatRelativeDay(dia, hoje)` e o total do
      dia) e `Modifier.animateItem()` nas linhas;
    - o botão «Importar».
  - `TransactionRow`:
    - à esquerda, o `CategoryAvatar` (ou `?` cinzento);
    - ao centro, o `displayName` e o nome da categoria (ou «Por classificar»);
    - à direita, o valor, a `WalTheme.colors.income` se for crédito;
    - quando a categoria muda, o avatar faz cross-fade.
  - O «hoje» vem de um `Clock` injetado (`di/ClockModule.kt`), para os testes fixarem a data.

- [ ] **Passo 1: testes que falham.**
  - `groupByDay` → dois dias com os totais certos.
  - `displayName` → `"Pingo Doce M"`, `"Fulano de Tal"` (IPS) e `"Clube Vila"` (DD).
  - `TransactionsViewModelTest` (BD de teste e Turbine): `setQuery("pingo")` → só esse grupo
    depois do *debounce* (`advanceTimeBy(300)`); `toggleUncategorized()` → só os que não têm
    categoria.
  - `TransactionsScreenTest`, com o relógio a 29/11/2026: aparecem `"Hoje"` e `"Pingo Doce M"`.
  - Capturas: a lista com 3 dias, e a lista vazia com um filtro ativo.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA. Gravar e ver as capturas.
- [ ] **Passo 3:** commit `feat(ui): movimentos com pesquisa, filtros e grupos por dia`.

### Tarefa 15: Categorias, regras e definições

**Ficheiros:**
- Criar `app/src/main/kotlin/pt/walintel/ui/categories/{CategoriesViewModel.kt,CategoriesScreen.kt,CategoryEditor.kt,IconCatalog.kt}`,
  `ui/rules/{RulesViewModel.kt,RulesScreen.kt}` e
  `ui/settings/{SettingsViewModel.kt,SettingsScreen.kt}`.
- Modificar `Routes.kt` (`CategoriesRoute`, `RulesRoute`, `ImportsRoute`) e `WalIntelRoot.kt` (o
  tema vem de `SettingsRepository.themeMode`).
- Testes em `app/src/test/kotlin/pt/walintel/ui/{categories,settings}/…`.

**Interfaces:**
- Consome: `CategoryRepository`, `RuleRepository` e `SettingsRepository` (T9); `reapplyRules`
  (T11).
- Produz:
  - `val iconCatalog: List<String>`: cerca de 60 nomes de Material Symbols (os das categorias de
    origem e outros comuns: `local_cafe`, `fastfood`, `pets`, `school`, `fitness_center`,
    `local_gas_station`, `phone_iphone`, `music_note`, `movie`, `child_care`, `spa`, …).
  - `CategoryEditor` (uma `ModalBottomSheet`):
    - nome obrigatório e único entre as não arquivadas, com o erro
      `"Já tens uma categoria com este nome."`;
    - uma grelha de ícones do `iconCatalog`;
    - a paleta de 12 cores;
    - o tipo, num grupo de botões ligados do Expressive: «Despesa», «Entrada», «Fora das
      contas»;
    - o interruptor «É de apostas», só na despesa;
    - uma pré-visualização ao vivo do `CategoryAvatar`.
  - `CategoriesScreen`:
    - os grupos «Despesas», «Entradas» e «Fora das contas»;
    - reordenar a arrastar (`sh.calvin.reorderable`, com vibração ao pegar e ao largar);
    - «Nova categoria»;
    - apagar com a confirmação (plurais) `"%1$s e %2$s usam esta categoria. Os movimentos ficam por classificar e as regras são apagadas."`,
      com `"1 movimento"`/`"%d movimentos"` e `"1 regra"`/`"%d regras"`. Depois chama
      `delete` e `reapplyRules()`.
  - `RulesScreen`: cada linha mostra `"<TEXTO> → <categoria>"` e
    `"<n> movimentos · aprendida|de origem|tua"`. Editar ou apagar chama `reapplyRules()`. Tem
    «Nova regra» (texto, campo e categoria).
  - `SettingsScreen`, com as secções:
    - Aparência: Tema (Escuro, Claro, Sistema);
    - Organização: Categorias, Regras;
    - Dados: Importações (lista com a data, o ficheiro e as novas/duplicadas);
    - Sobre: a versão (`BuildConfig.VERSION_NAME`) e «Procurar atualizações», que fica ligado
      na T18.
  - As entradas fazem a transição partilhada (o título da linha passa a título do ecrã).

- [ ] **Passo 1: testes que falham.**
  - Gravar `Supermercado` outra vez → aparece o erro.
  - Criar «Cafés» → aparece em Despesas.
  - Apagar uma categoria com 2 movimentos não manuais e 1 regra → a confirmação começa por
    `"2 movimentos e 1 regra usam esta categoria."`. Depois de confirmar, os movimentos ficam
    sem categoria, a não ser que batam noutra regra.
  - O tema «Claro» → `SettingsRepository.themeMode` emite `LIGHT` e o `MaterialTheme.colorScheme.background`
    passa a `0xFFF5F6FA`.
  - Capturas: as categorias, o editor aberto e as definições.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA. Gravar e ver as capturas.
- [ ] **Passo 3:** commit `feat(ui): categorias, regras e definições`.

### Tarefa 16: Detalhe do movimento e categorizar

**Ficheiros:** criar `app/src/main/kotlin/pt/walintel/ui/transactions/{TransactionDetailSheet.kt,CategoryPickerSheet.kt,DetailViewModel.kt}`;
ligar o toque em `TransactionRow`; testes em
`app/src/test/kotlin/pt/walintel/ui/transactions/{DetailTest.kt,DetailScreenshotTest.kt}`.

**Interfaces:**
- Consome: `RuleLearner` (T11), `CategoryEditor` (T15) e `displayName` (T14).
- Produz:
  - `TransactionDetailSheet`, uma `ModalBottomSheet` com:
    - o valor em `AmountText` grande, o nome, a data, a descrição original, o tipo e o saldo
      após;
    - as colunas extra que vierem;
    - a nota editável (grava com *debounce* de 500 ms);
    - a linha «Categoria»;
    - «Repor automática», num movimento manual.
  - `CategoryPickerSheet`: uma grelha de avatares com o nome, com «Nova» (abre o `CategoryEditor`)
    e a categoria atual marcada.
- **Pergunta depois de escolher** (um `AlertDialog`, só se `suggestion(tx) != null`):
  - título `"Sempre que aparecer \"%s\"?"`;
  - texto, com n > 0 (plurais): `"Há mais %1$d movimento assim. Passa para %2$s, e os próximos também."` /
    `"Há mais %1$d movimentos assim. Passam todos para %2$s, e os próximos também."`;
  - texto, com n = 0: `"Os próximos movimentos de %1$s passam a %2$s."`;
  - botões «Sim, sempre» e «Só este»;
  - no fim, uma snackbar `"%d movimentos atualizados"` (plurais; só com n > 0) e
    `HapticFeedbackType.Confirm`.

- [ ] **Passo 1: testes que falham** (BD com três `PADARIA AURORA` não manuais):
  - abrir um e escolher Supermercado → aparece `"Há mais 2 movimentos assim."`;
  - «Sim, sempre» → há uma regra `LEARNED` `PADARIA AURORA` e os 3 ficam em Supermercado;
  - noutra BD igual, «Só este» → só esse muda, fica manual e não se cria nenhuma regra;
  - num movimento `SALARY` não há pergunta;
  - capturas do detalhe e do seletor.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA. Gravar e ver as capturas.
- [ ] **Passo 3:** commit `feat(ui): detalhe do movimento e categorizar com regra`.

### Tarefa 17: Início (versão 1)

**Ficheiros:** criar `app/src/main/kotlin/pt/walintel/ui/home/{HomeViewModel.kt,HomeScreen.kt,CategoryBars.kt,MonthHeader.kt}`;
ligar ao `HomeRoute`; testes em
`app/src/test/kotlin/pt/walintel/ui/home/{HomeViewModelTest.kt,HomeScreenTest.kt,HomeScreenshotTest.kt}`.

**Interfaces:**
- Consome: `summarizeMonth` (T8); `observeMonth`, `observeLatest`, `observeUncategorizedCount` e
  `observeMonthsWithData` (T9); `rememberXlsxPicker` e `ImportViewModel` (T12, T13).
- Produz:
  - `data class HomeUiState(val hasData: Boolean, val month: YearMonth?, val firstMonth: YearMonth?, val lastMonth: YearMonth?, val balanceCents: Long?, val balanceDate: LocalDate?, val summary: MonthSummary?, val categories: Map<Long, CategoryEntity>, val uncategorizedCount: Int)`
  - `@HiltViewModel class HomeViewModel { val state: StateFlow<HomeUiState>; fun showMonth(m: YearMonth) }`.
    O mês inicial é o do último movimento.
  - `HomeScreen`:
    - **topo:** `MonthHeader`, com `‹ <formatMonthYear> ›` e o ⚙;
    - **mês:** um `HorizontalPager` do primeiro ao último mês com dados, e as setas a mover o
      pager. As setas desligam-se nas pontas e o título troca com `AnimatedContent` a deslizar;
    - **saldo:** `"Saldo da conta · a %s"` (`formatShortDay`) e o saldo em `AmountText`
      `displayMedium`;
    - **mosaicos:** Entrou, Saiu e Sobrou, com `"%d%% poupado"`;
    - **chip** `"%d por classificar"` (plurais), que navega para Movimentos com esse filtro;
    - **«Por categoria»:** `CategoryBars`, desenhadas em `Canvas`, com as despesas (as 8 maiores
      e «Outras»). A largura é relativa ao maior valor absoluto e cada barra cresce com mola e
      em cascata. Uma categoria com total negativo (ganhou) aparece a verde com `+`. Tocar numa
      barra navega para Movimentos filtrados pela categoria e pelo mês;
    - **«Importar»:** um `PrimaryButton`.
- **Estados vazios:**
  - sem movimentos nenhuns: `EmptyState(title = "Importa o primeiro extrato", text = "No site ou na app do banco, exporta os movimentos em Excel e abre o ficheiro com a WalIntel, ou escolhe-o aqui.", action = "Escolher ficheiro")`;
  - num mês sem movimentos: `"Sem movimentos em %s."`.

- [ ] **Passo 1: testes que falham.**
  - **`HomeViewModelTest`:** com os movimentos r1–r3 da T7, o mês inicial é novembro de 2026,
    `balanceCents 116800`, `summary.outCents 6200` e `uncategorizedCount 1`.
  - **`HomeScreenTest`:**
    - com a BD vazia aparece `"Importa o primeiro extrato"`;
    - com r1–r3 aparecem `"Novembro 2026"`, `"1.168,00 €"` (depois de assentar) e
      `"1 por classificar"`, e a seta ‹ está desligada;
    - com movimentos em setembro e novembro, ‹ a partir de novembro mostra
      `"Sem movimentos em Outubro 2026."`.
  - **Capturas:** o Início com dados (escuro e claro) e o vazio.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA. Gravar e ver as capturas.
- [ ] **Passo 3:** commit `feat(ui): Início com saldo, Entrou/Saiu/Sobrou e Por categoria`.

### Tarefa 18: Atualizações dentro da app

**Ficheiros:**
- Criar `app/src/main/kotlin/pt/walintel/update/{GitHubReleases.kt,UpdateChecker.kt,ApkDownloader.kt,ApkInstaller.kt,InstallResultReceiver.kt}`
  e `ui/update/{UpdateViewModel.kt,UpdateDialog.kt,UpdateBanner.kt}`.
- Modificar o manifesto (`REQUEST_INSTALL_PACKAGES`, `INTERNET` e o receiver), `SettingsScreen` e
  `HomeScreen`.
- Testes em `app/src/test/kotlin/pt/walintel/update/…` e um JSON de exemplo em
  `app/src/test/resources/releases.json`.

**Interfaces (produz):**
- `@Serializable data class Release(val tagName: String, val htmlUrl: String, val body: String?, val assets: List<ReleaseAsset>)`
  e `@Serializable data class ReleaseAsset(val name: String, val browserDownloadUrl: String, val size: Long, val digest: String?)`
  (campos `snake_case` do GitHub por `@SerialName`).
- `class GitHubReleases(client: OkHttpClient, baseUrl: HttpUrl = "https://api.github.com/".toHttpUrl()) { suspend fun latest(): Release? }`:
  `GET repos/pointerjs00/walintel/releases/latest`; um 404 dá `null`; os erros de rede lançam.
- `fun isNewer(candidate: String, current: String): Boolean` (semver, sem o `v`).
- `sealed interface UpdateCheck { data object UpToDate; data class Available(val version: String, val notes: String, val asset: ReleaseAsset); data object Unavailable }`
  e `class UpdateChecker { suspend fun check(current: String = BuildConfig.VERSION_NAME): UpdateCheck }`.
  O asset é `WalIntel-<versão>.apk`; sem ele, `Unavailable`.
- `class UpdatePolicy(settings, clock) { suspend fun shouldCheckOnOpen(): Boolean; suspend fun shouldNotify(version: String): Boolean }`:
  procura ao abrir no máximo uma vez em 24 h e não volta a avisar uma versão já avisada.
- `class ApkDownloader(client) { suspend fun download(asset: ReleaseAsset, dir: File, onProgress: (Long, Long) -> Unit): File }`:
  - escreve para `<nome>.part` e calcula o SHA-256 enquanto escreve;
  - no fim, confirma o tamanho e, se houver `digest` `sha256:…`, o hash, e renomeia;
  - uma falha ou um cancelamento da *coroutine* apaga o `.part`;
  - um tamanho ou hash errado lança `DownloadVerificationException`.
- `class ApkInstaller(context) { fun canInstall(): Boolean; fun openInstallPermissionSettings(); suspend fun install(apk: File) }`:
  - instala por `PackageInstaller` numa sessão `MODE_FULL_INSTALL`;
  - a partir da API 31, pede `setRequireUserAction(USER_ACTION_NOT_REQUIRED)`;
  - o `InstallResultReceiver` trata o `STATUS_PENDING_USER_ACTION`, abrindo a confirmação do
    sistema.
- **Textos:**
  - `"Estás na versão mais recente (%s)."`
  - `"Há uma versão nova: %s."`, com «O que muda» (as notas) e os botões «Atualizar» /
    «Agora não»
  - `"A descarregar a versão %s"`, `"%1$s de %2$s MB"`, com o `LinearWavyProgressIndicator` do
    Expressive e «Cancelar»
  - `"O download falhou: %s"`
  - `"Não foi possível ver se há versão nova. Tenta mais tarde."`
  - sem autorização: `"Para atualizar, dá autorização à WalIntel para instalar apps."` e
    «Dar autorização»
  - no Início, uma faixa `"Há uma versão nova: %s"` com «Atualizar», dispensável (marca a versão
    como avisada).

- [ ] **Passo 1: testes que falham.**
  - **`releases.json` (MockWebServer):** `latest()` lê a tag, as notas, os assets e o `digest`;
    um 404 dá `null`.
  - **`isNewer`:** `("0.1.1","0.1.0")` dá true, `("0.1.0","0.1.0")` false, `("0.10.0","0.9.3")`
    true e `("v0.2.0","0.1.9")` true.
  - **`check`:** sem asset `.apk` dá `Unavailable`.
  - **`UpdatePolicy`** (relógio falso): não procura duas vezes em 24 h e não avisa a versão já
    avisada.
  - **`ApkDownloader`:** a correr bem, cria o ficheiro e chama o progresso até `(t, t)`. Com o
    tamanho errado, ou com o hash errado, lança e a pasta fica vazia. Cancelado a meio, a pasta
    fica vazia.
  - **`UpdateViewModelTest`** (falsos): Available → «Atualizar» → progresso → o instalador é
    chamado com o ficheiro; «Cancelar» a meio não instala; sem autorização, pede autorização.
- [ ] **Passo 2:** correr → FALHA; implementar; correr → PASSA. `./gradlew :app:assembleDebug`
  compila.
- [ ] **Passo 3:** commit `feat(atualizar): procurar e instalar versões novas dentro da app`.

### Tarefa 19: APK assinado, testes no GitHub e primeira release

**Ficheiros:** modificar `app/build.gradle.kts` (`signingConfigs.release` lido de
`keystore.properties`, que é ignorado; `isMinifyEnabled` e `isShrinkResources` no release; a
tarefa `packageRelease`); criar `.github/workflows/check.yml`.

**Interfaces (produz):**
- `./gradlew :app:packageRelease`: depende de `assembleRelease`, copia o APK para
  `dist/WalIntel-<versionName>.apk` e imprime o tamanho e o SHA-256. A versão tem uma fonte só,
  o `versionName` do Gradle, que o atualizador lê por `BuildConfig`.
- `check.yml`: em cada push e PR, JDK 21 e
  `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug`. Não corre o
  `verifyRoborazziDebug`, porque as capturas variam entre sistemas operativos. Não usa segredos.

- [ ] **Passo 1:** gerar a chave fora do repositório:
  `keytool -genkeypair -keystore "$HOME/walintel-release.keystore" -alias walintel -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=WalIntel" -storepass <aleatória> -keypass <a mesma>`
  (o `keytool` do JBR). Escrever `keystore.properties` (`storeFile`, `storePassword`,
  `keyAlias`, `keyPassword`) e confirmar com `git status` que não aparece. **Avisar o
  utilizador** para guardar o keystore e o `keystore.properties` num sítio seguro: sem eles, não
  há como instalar uma versão nova por cima.
- [ ] **Passo 2:** `./gradlew :app:packageRelease` gera `dist/WalIntel-0.1.0.apk`. Confirmar com
  `apksigner verify --print-certs` que está assinado com a chave nova.
- [ ] **Passo 3: verificação no telemóvel** (`adb install -r dist/WalIntel-0.1.0.apk`), com a
  build de release (para apanhar problemas do R8):
  - abrir o Excel real com «Abrir com → WalIntel», com a app fechada e com ela aberta;
  - importar os dois extratos; o saldo bate com a app do banco;
  - reimportar dá `0 movimentos novos`;
  - categorizar um comerciante faz a pergunta e a regra aplica-se aos outros;
  - o voltar com pré-visualização, a troca de mês, as barras e os dígitos animam sem engasgar.
  O resultado de cada ponto vai para o «Estado».
- [ ] **Passo 4:** commit `build: APK assinado, empacotar e testes no GitHub`.
- [ ] **Passo 5: com autorização explícita do utilizador**, criar o repositório público
  `pointerjs00/walintel`, fazer push do `main` e criar a release `v0.1.0` com
  `WalIntel-0.1.0.apk`. A seguir, «Procurar atualizações» na app tem de dizer
  `"Estás na versão mais recente (0.1.0)."`.

---

## Estado

- **Tarefas 1–19 feitas e revistas.** A fase 1 saiu como 0.1.0 e depois 0.1.1 (com o plano 1b):
  o `main` tem um só commit, `3dfc59b` («WalIntel 0.1.1»), no repositório público, com a
  release v0.1.1. A chave de assinatura e as suas propriedades ficam fora do repositório.
- **Por registar aqui:** o resultado do passo 3 (o teste no telemóvel com o APK de release).
- **Decisões tomadas durante a execução:** em `.superpowers/sdd/2026-12-02-walintel-plano-1-base/progress.md`
  (local; R1–R29).
- **Decisões do utilizador:** ver «Decidido pelo utilizador» no design.
- O plano seguinte é o `2026-12-02-walintel-plano-2-estatisticas.md`.
