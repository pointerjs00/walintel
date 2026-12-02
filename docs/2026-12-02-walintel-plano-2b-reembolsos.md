# WalIntel — plano 2b: ligar qualquer entrada a uma despesa (0.2.1)

> **Para agentes:** usar superpowers:subagent-driven-development. Ledger em
> `.superpowers/sdd/2026-12-02-walintel-plano-2b-reembolsos/progress.md`.

**Pedido do utilizador (depois de instalar a 0.2.0):** a opção de ligar a uma despesa não
aparecia num crédito «MB CREDIT VOUCHER» (uma devolução de uma loja), porque a pergunta só aparecia
em transferências recebidas (`TRANSFER_IN`).

**Design e regras:** `docs/2026-12-02-walintel-design.md` (dica E). Mantêm-se as do plano 2 (R5: um
crédito ligado segue a categoria da despesa; os manuais nunca mudam por regras).

## Decisões (minhas; o utilizador delegou o design)

- **Quem pode ser ligado:** qualquer movimento com `amountCents > 0`, ainda não ligado, cujo tipo
  não seja `SALARY`.
- **Sem categoria:** a secção «De onde vem isto?» aparece como hoje, com «É reembolso de…» e
  «É rendimento».
- **Com categoria automática** (dada por uma regra, `categoryManual = false`): aparece uma linha
  discreta, «Ligar a uma despesa», que abre a mesma `RefundSheet`. Ligar substitui a categoria pela
  da despesa, como manual.
- **Com categoria escolhida à mão:** também aparece «Ligar a uma despesa». Ligar é uma ação
  explícita do utilizador, por isso não fere a regra dos manuais.
- **«Recebido de pessoas» na Análise (passa a «Reembolsos e devoluções»):** o «%d por ligar» passa a contar também os outros créditos
  sem categoria que não são ordenado. O filtro que abre mostra a mesma lista: «Por classificar» +
  «Entradas» do mês, sem os ordenados.
- **Versão:** passa a `versionName "0.2.1"`, `versionCode 4`.

---

### Tarefa 1: ligar qualquer entrada a uma despesa

**Ficheiros:**
- `ui/transactions/{TransactionDetailSheet.kt,DetailViewModel.kt}`
- `analysis/AnalysisRepository.kt` (`toLinkCount`)
- O filtro aberto pela Análise, com uma forma de excluir os ordenados, por exemplo
  `TransactionFilter.excludeSalary` ou um filtro por tipo.
- `res/values/strings.xml`, `app/build.gradle.kts`.
- Os testes e as capturas.

- [ ] **Passo 1: testes que falham.**
  - **Qual opção aparece:**
    - um crédito «MB CREDIT VOUCHER» (`OTHER`, +64,90 €, sem categoria) mostra «De onde vem isto?»;
    - um crédito com categoria automática mostra «Ligar a uma despesa»;
    - um crédito manual também mostra «Ligar a uma despesa»;
    - um ordenado e um débito não mostram nenhuma das duas;
    - um crédito já ligado mostra «Reembolso de… / Desligar».
  - **Ligar um crédito com categoria:** fica com a categoria da despesa e manual. Ao «Desligar»,
    volta às regras.
  - **«Por ligar»:** conta o «MB CREDIT VOUCHER» e não conta o ordenado; a lista que abre tem os
    mesmos movimentos.
- [ ] **Passo 2:** implementar e correr
  `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. Gravar e **ver**
  as capturas.
- [ ] **Passo 3:** commit `feat(ui): ligar qualquer entrada a uma despesa`.
- [ ] **Passo 4:** `./gradlew :app:packageRelease` → `dist/WalIntel-0.2.1.apk`, com o certificado
  `4d4a0a9b…e7c70b`.

## Estado

- Plano escrito a 2026-12-02.
- Tarefa 1 feita (`feat(ui): ligar qualquer entrada a uma despesa`), revista e aprovada. Acertos
  da revisão em `fix(ui): por ligar visível e acertos`: chip «Por ligar» removível na lista,
  «Ligar a uma despesa» escondido em categorias de entrada, secção da Análise passa a
  «Reembolsos e devoluções», design (dica E) atualizado.
- `dist/WalIntel-0.2.1.apk` gerado. Próximo passo: perguntar ao utilizador antes do push e da
  release no GitHub.
