# Bloqueio da app — plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Pedir a impressão digital, o rosto ou o PIN do telemóvel ao abrir a app e ao voltar
depois de mais de 1 minuto fora (0.4.0).

**Architecture:** Um `AppLock` singleton guarda o estado (bloqueada ou não). Recebe os eventos
do processo (`ProcessLifecycleOwner`) e um relógio monotónico, e combina-os com a definição e a
disponibilidade do bloqueio no telemóvel. A `MainActivity` mostra um `LockGate`: o ecrã de
bloqueio ou a app, esta dentro de um `SaveableStateHolder`. O pedido vem de
`rememberAuthenticationLauncher` (`androidx.biometric:biometric-compose` 1.4.0).

**Tech Stack:** Kotlin, Compose, Hilt, DataStore, androidx.biometric 1.4.0, lifecycle-process.

**Spec:** `docs/2026-12-03-walintel-bloqueio-design.md`

## Global Constraints

- O intervalo é de 60 000 ms em segundo plano, medido com `SystemClock.elapsedRealtime`.
- A definição `app_lock` (boolean) fica ligada por omissão. Se a definição não se conseguir ler
  a tempo, conta como ligada.
- Sem bloqueio de ecrã no telemóvel (`BIOMETRIC_WEAK or DEVICE_CREDENTIAL` diferente de
  `BIOMETRIC_SUCCESS`), a app nunca fica bloqueada.
- Os textos são em pt-PT, a tratar por tu:
  - «Desbloquear»;
  - «Bloquear a app»;
  - «Impressão digital, rosto ou PIN ao abrir e depois de 1 minuto fora»;
  - «Define um bloqueio de ecrã no telemóvel para usar isto»;
  - «Privacidade»;
  - o título do pedido: «Desbloquear o WalIntel».
- `versionName "0.4.0"`, `versionCode 6`.
- Sem dados reais nos testes nem nos documentos.
- O gate antes de cada commit é
  `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug`.

## Review Focus

- Rodar o ecrã com a app desbloqueada não pode voltar a bloquear (o processo não passa a segundo
  plano).
- O tempo que o pedido de PIN do sistema passa à frente da app não pode voltar a bloquear depois
  do sucesso.
- Um ficheiro recebido por «Abrir com» com a app bloqueada é importado depois de desbloquear.
- Um telemóvel sem bloqueio de ecrã abre a app diretamente, e os testes Robolectric que abrem a
  `MainActivity` continuam a passar.
- Desligar o bloqueio nas Definições só acontece depois de te autenticares com sucesso.

---

### Task 1: AppLock e a definição

**Files:**
- Create: `app/src/main/kotlin/pt/walintel/security/AppLock.kt`, `security/DeviceLock.kt`, `di/SecurityModule.kt`
- Modify: `SettingsRepository.kt` (`appLock: Flow<Boolean>`, `setAppLock`), `libs.versions.toml`, `app/build.gradle.kts` (biometric, biometric-compose, lifecycle-process)
- Test: `app/src/test/kotlin/pt/walintel/security/AppLockTest.kt`, `SettingsRepositoryTest.kt`

**Interfaces:**
- `fun interface DeviceLock { fun isAvailable(): Boolean }`, com a implementação por
  `BiometricManager`.
- `class AppLock(enabled: Flow<Boolean>, deviceLock: DeviceLock, now: () -> Long, scope)`, com:
  - `state: StateFlow<LockState>`, em que `LockState` é `UNKNOWN`, `LOCKED` ou `UNLOCKED`;
  - `onBackground()` e `onForeground()`;
  - `unlocked()`;
  - `authenticating(Boolean)`, para ignorar o segundo plano causado pelo próprio pedido.
- O `AppLock` regista-se no `ProcessLifecycleOwner` em `WalIntelApplication`.

Os testes, com relógio falso:
- arranque com o bloqueio ligado: `LOCKED`;
- desligado: `UNLOCKED`;
- sem bloqueio no telemóvel: `UNLOCKED`;
- 59 s fora não bloqueia; 61 s bloqueia;
- com `authenticating(true)`, 5 minutos fora não bloqueiam;
- desligar com a app bloqueada desbloqueia;
- a definição ilegível dá `LOCKED`.

### Task 2: LockGate e a MainActivity

**Files:**
- Create: `ui/lock/LockScreen.kt` (`LockGate`, `LockScreen`)
- Modify: `MainActivity.kt` (gate; splash até o estado deixar de ser `UNKNOWN`;
  `setRecentsScreenshotEnabled` na API 33+), `strings.xml`
- Test: `app/src/test/kotlin/pt/walintel/ui/lock/LockGateTest.kt`

**Interfaces:** `LockGate(state, onAuthenticate: () -> Unit, error: String?, content)`.
- Com `LOCKED`, mostra o `LockScreen` e chama `onAuthenticate` uma vez ao aparecer.
- Com `UNLOCKED`, compõe `content` dentro de um `SaveableStateProvider("app")`.

Os testes:
- `LOCKED` não compõe o conteúdo (nenhum nó com o texto do conteúdo) e mostra «Desbloquear»;
- tocar em «Desbloquear» chama `onAuthenticate`;
- o estado `rememberSaveable` do conteúdo sobrevive a `UNLOCKED` → `LOCKED` → `UNLOCKED`;
- os testes Hilt existentes da `MainActivity` continuam a passar.

### Task 3: Definições e versão

**Files:**
- Modify: `SettingsScreen.kt` (grupo «Privacidade» com `AppLockSwitch`), `SettingsViewModel.kt`, `strings.xml`, `app/build.gradle.kts` (0.4.0, 6)
- Test: `app/src/test/kotlin/pt/walintel/ui/settings/AppLockSwitchTest.kt`

O `AppLockSwitchRow(checked, available, onCheckedChange)`:
- quando `available = false`, fica desativado e mostra a nota;
- ligar grava logo;
- desligar chama `onRequestDisable`, que pede a autenticação e só grava `false` depois do sucesso.

Os testes:
- a linha desativada mostra a nota;
- tocar com o bloqueio ligado chama `onRequestDisable` e não grava `false`.

## Estado

Branch `plano-4-bloqueio`, no worktree `.claude/worktrees/plano-3-contas` (por cima do 0.3.0).

- [x] Task 1 (8723a3a). O `AppLock` só lê a definição enquanto alguém observa `state`
  (`WhileSubscribed`) e é criado de forma preguiçosa na `WalIntelApplication`
  (`dagger.Lazy`). Assim, um processo arrancado só para trabalho em segundo plano não corre nada,
  e o `RecapStartupTest`, que espera que o scope da app esvazie, não fica pendurado.
- [x] Task 2 (eb03caf). Os testes Hilt correm sem bloqueio de ecrã (`FakeDeviceLockModule`
  substitui o `DeviceLockModule`). O `LockedAppHiltTest` liga-o e prova que o ficheiro recebido
  espera pelo desbloqueio.
- [x] Task 3 (cebc8eb). Grupo «Privacidade» nas Definições; versão 0.4.0 (6).
- [x] Revisão final do branch inteiro. Corrigido:
  - o estado passa a ser calculado de forma síncrona (`onForeground` muda-o logo e a
    `MainActivity` espelha-o com `Main.immediate`), por isso nada aparece por um frame;
  - o tempo fora só é perdoado se o pedido tiver sucesso (cancelar conta), e um pedido sem
    resposta deixa de contar ao fim de `PROMPT_MAX_MS`;
  - o `promptKey` faz o pedido abrir sozinho ao voltar do segundo plano, mas não depois do ecrã
    de PIN;
  - a miniatura nas Recentes só fica escondida quando há bloqueio de ecrã;
  - novos testes do desligar só com sucesso.
  Ficam por fazer (pequenos):
  - Recentes nas APIs 28–32 (o spec aceita);
  - sem texto de erro se o bloqueio de ecrã for removido com o ecrã de bloqueio aberto;
  - nenhum teste ao nível da activity da rotação.
- [x] Publicada a 0.4.0 com autorização do utilizador: commit único db1a8c0 na main, release
  v0.4.0 com o APK (SHA-256 b2a45178…45fc, certificado verificado).
- Próximo passo: rever o design e a navegação da app com o utilizador, antes da wishlist.
