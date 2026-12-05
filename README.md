# WalIntel

**WalIntel** é uma app Android pessoal que transforma o extrato do banco numa imagem clara do teu
dinheiro: para onde vai, o que mudou e onde podes gastar menos ou gastar melhor.

## O conceito

O banco já tem todos os teus movimentos, mas mostra-os como uma lista sem significado. O WalIntel
lê o Excel que o banco exporta e organiza-o por categorias que tu defines. A partir daí mostra
métricas e dicas concretas, como «Em Refeições já gastaste mais do que em todo o mês passado e
ainda faltam 13 dias».

Três princípios guiam a app:

- **Os dados financeiros não saem do telemóvel.** O extrato, as categorias e os saldos nunca
  são enviados para lado nenhum e não há conta, sincronização nem ligação ao banco. Só a
  wishlist usa um servidor opcional, teu (um Raspberry Pi com Tailscale), que só vê os links e
  os preços dos produtos. Ver [`server/deploy/README.md`](server/deploy/README.md).
- **Os números têm de estar certos.** Nada se conta duas vezes. Um reembolso não é rendimento, e
  uma compra paga por outra pessoa não é um gasto teu. Uma estatística errada estraga a confiança
  na app toda.
- **Pouco trabalho manual.** A app aprende as regras de categorização à medida que usas, para não
  teres de classificar tudo todos os meses.

## O que faz hoje (0.8.1)

- **Importar:** lê o extrato da conta à ordem (`.xlsx`) e o do cartão refeição (`.xls`). Podes
  escolher o ficheiro na app ou usar «Abrir com» a partir de outra app. Os movimentos repetidos
  nunca se duplicam. O saldo do cartão é calculado a partir do histórico.
- **Categorizar:** as categorias são tuas (nome, ícone, cor e tipo). A app traz regras de origem e
  aprende uma regra nova sempre que categorizas um movimento. Também podes categorizar vários
  movimentos de uma vez.
- **Início:** o saldo de cada conta, o que entrou, saiu e sobrou no mês, os gastos por categoria e
  a dica mais relevante.
- **Análise:** os últimos 6 meses, o saldo ao longo do tempo, os pagamentos fixos e o seu custo
  anual, os pequenos gastos, os padrões por dia da semana, os reembolsos e o saldo das apostas.
- **Dicas:** alertas de ritmo, orçamentos por categoria com avisos aos 80% e aos 100%, subidas nos
  pagamentos fixos e uma notificação com o resumo do mês.
- **Reembolsos:** ligas uma entrada à despesa que reembolsa e só a tua parte conta como gasto.
- **Acertos:** marcas compras (toda a compra ou só uma parte) como sendo de outra pessoa e as
  transferências dela como pagamentos. A app diz quanto cada pessoa te deve.
- **Wishlist:** colas o link de um produto e a app mostra o nome, o preço, a imagem e o histórico
  de preço, procura o mesmo produto noutras lojas e avisa quando o preço baixa. Diz quanto tempo
  demoras a juntar o dinheiro e liga a compra ao movimento do extrato. O servidor procura na
  Globaldata, PCComponentes, Rádio Popular e Amazon.es. A Worten, a FNAC e a Darty bloqueiam o
  servidor: o preço delas lê-se no telemóvel, em «Atualizar». Essas lojas e a PCDiga encontram-se
  com «Procurar no telemóvel».
- **Atualizações dentro da app:** cada versão nova chega ao telemóvel sem passar por uma loja.

## Para onde vai

1. **Bloqueio:** impressão digital, rosto ou PIN ao abrir a app e ao voltar a ela.
2. **Investimentos:** a carteira de ETFs ao lado das contas, com o património total, um plano de
   reforços mensais, uma alocação-alvo e os valores para o IRS.
3. **Cópias de segurança cifradas** de tudo o que o Excel não recupera: categorias, regras,
   ligações e pessoas.

## Como é feita

Kotlin e Jetpack Compose com Material 3 Expressive, animações por molas e transições partilhadas.
A lógica (leitores dos ficheiros, análise e dicas) vive num módulo Kotlin puro (`:core`) com testes
próprios. A app (`:app`) usa Room, Hilt, WorkManager e Navigation 3. O desenho completo está em
[`docs/`](docs/).
