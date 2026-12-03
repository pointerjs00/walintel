# WalIntel — design: bloqueio da app (0.4.0)

Design curto, aprovado na conversa. Parte da fase 4 do design geral
(`2026-12-02-walintel-design.md`, «Proteção, cópias e polimento»).

## Porquê

A app mostra saldos e movimentos. Quem pegar no telemóvel desbloqueado não os deve ver sem se
autenticar, e a miniatura nas «Recentes» também não os deve mostrar.

## Objetivos, não-objetivos, anti-objetivos

- **Objetivos:**
  - pedir a impressão digital, o rosto ou o PIN/padrão do telemóvel ao abrir a app e ao voltar
    depois de mais de 1 minuto fora;
  - esconder a miniatura nas «Recentes» enquanto o bloqueio estiver ligado.
- **Não-objetivos:**
  - um PIN próprio da app;
  - cifrar a base de dados;
  - o modo discreto (`•••`), que fica para depois;
  - bloquear as notificações.
- **Anti-objetivos:**
  - ficar fechado fora da app, por exemplo num telemóvel sem bloqueio de ecrã ou depois de
    cancelar o pedido;
  - pedir outra vez ao rodar o ecrã ou ao voltar do seletor de ficheiros dentro do minuto;
  - mostrar valores por trás do ecrã de bloqueio, mesmo por um instante;
  - perder um ficheiro recebido por «Abrir com» enquanto a app está bloqueada.

## Abordagens

- **(escolhida) O pedido do sistema** (`androidx.biometric` 1.4.0, com
  `rememberAuthenticationLauncher` do `biometric-compose`): biometria de classe 2 ou mais, com o
  PIN/padrão do telemóvel como alternativa. Funciona com a `ComponentActivity` que a app já usa.
- `BiometricPrompt` clássico: obriga a uma `FragmentActivity`. É a mesma coisa, com mais peso.
- PIN próprio da app: mais código e outro segredo para guardar, e o pedido do sistema já o cobre.

## Design

- **Quando bloqueia:** ao arrancar e quando a app volta ao primeiro plano depois de mais de
  60 s em segundo plano.
  - O tempo conta-se com o relógio monotónico (`SystemClock.elapsedRealtime`), por isso mudar a
    hora do telemóvel não engana o bloqueio.
  - «Segundo plano» é o do processo (`ProcessLifecycleOwner`), por isso rodar o ecrã não conta.
  - O tempo que o pedido de PIN do sistema passa à frente da app também não conta.
- **Ecrã de bloqueio:** logótipo, «WalIntel» e o botão «Desbloquear».
  - O pedido abre sozinho quando o ecrã aparece.
  - Se cancelares, ficas no ecrã até tocares em «Desbloquear». Se der erro (por exemplo,
    demasiadas tentativas), o texto do sistema aparece por baixo do botão.
  - O conteúdo da app nem é composto enquanto o ecrã está bloqueado. A pilha de navegação é
    guardada (`SaveableStateHolder`), por isso, ao desbloquear, voltas ao ecrã onde estavas.
  - O ficheiro recebido por «Abrir com» e o pedido do resumo do mês esperam pelo desbloqueio.
- **Arranque:** o ecrã de arranque espera também pela definição do bloqueio. Se não a conseguir
  ler a tempo, assume ligado.
- **Sem bloqueio de ecrã no telemóvel:** a app nunca bloqueia. Nas Definições, o interruptor
  fica desativado com a nota «Define um bloqueio de ecrã no telemóvel para usar isto».
- **Recentes:** com o bloqueio ligado, `setRecentsScreenshotEnabled(false)` (Android 13 ou mais
  recente), que esconde a miniatura sem impedir capturas de ecrã.
- **Definições, grupo «Privacidade»:** o interruptor «Bloquear a app», ligado por omissão.
  Desligá-lo pede autenticação. Ligá-lo não pede.
- **Versão:** `versionName "0.4.0"`, `versionCode 6`.

## Deixado ao construtor

- O aspeto exato do ecrã de bloqueio, dentro do Material 3 Expressive da app.
- Os textos dentro do tom da app.
