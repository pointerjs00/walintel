# WalIntel — design: cartão refeição e acertos (0.3.0)

## Porquê

Outras pessoas podem fazer compras com o cartão refeição e depois transferir o valor para a conta
à ordem. Hoje a app só lê o extrato da conta à ordem: não vê essas compras. Essas transferências ou
ficam como rendimento ou abatem a um gasto que não é delas. Objetivos:

1. importar o extrato do cartão refeição (o `.xls` que o banco descarrega);
2. **acertar as contas**: saber quanto cada pessoa deve do que gastou com o cartão e quanto já
   pagou.

## Objetivos, não-objetivos, anti-objetivos

- **Objetivos:** ler o `.xls` do cartão; ter duas contas na app; os gastos do cartão contam como
  gastos do utilizador; marcar compras como «de outra pessoa» e ver o saldo com essa pessoa.
- **Não-objetivos:** outras contas ou bancos além destas duas; contas criadas pelo utilizador;
  dividir uma compra entre várias pessoas.
- **Anti-objetivos:**
  - estragar o saldo da conta à ordem ou o reconhecimento de duplicados que já funciona;
  - contar o mesmo dinheiro duas vezes, como gasto meu e como dívida deles;
  - pôr o ficheiro real ou dados dele no repositório. `/*.xls` já está no `.gitignore` e os
    testes usam um `.xls` inventado.

## O ficheiro do cartão (só a estrutura; visto sem ler os valores)

- Excel 97–2003 binário (BIFF8 dentro de um contentor OLE2/CFB; começa por `D0 CF 11 E0`), uma
  folha.
- Linhas de título, entre elas «… Movimentos de Cartão» e «Nº Cartão …», e depois o cabeçalho
  `Data Operação | Data Valor | Descrição | Montante`.
- Todas as células são texto:
  - datas `dd-MM-yyyy`;
  - montante `-12,34 EUR` / `150,00 EUR`, sem separador de milhares nos dados vistos, mas a
    aceitar `1.234,56`.
- Mais recente primeiro. Data Valor = Data Operação em todas as linhas vistas.
- **Não há coluna de saldo, mas o ficheiro traz todo o histórico desde a criação do cartão**
  (palavra do utilizador). Foi verificado no ficheiro real: o movimento mais antigo é um
  carregamento e a soma acumulada nunca fica negativa. O saldo é, portanto, a soma de todos os
  movimentos.
- As entradas são carregamentos com uma descrição sempre igual; as saídas são compras com o nome
  da loja.
- Pode haver duas linhas iguais (mesmo dia, descrição e montante).

## Abordagens consideradas

**Ler o `.xls`:**

- **(escolhida) Leitor próprio mínimo em `:core`** (contentor CFB + registos BIFF8 de células de
  texto e número). Fica pequeno, sem dependências, e endurecido como o `XlsxReader`.
- Apache POI (HSSF): pesado (vários MB), reflexão e problemas com o R8; demasiado para 4 colunas.
- Pedir ao utilizador para converter para `.xlsx`: atrito a cada importação.

**Contas:**

- **(escolhida) Coluna `account` nos movimentos, com um enum fixo** `CHECKING`, `MEAL_CARD`. São
  só duas contas, conhecidas.
- Tabela de contas criada pelo utilizador: flexível, mas sem pedido para isso (YAGNI).
- Base de dados separada para o cartão: impede ligar a transferência de outra pessoa às compras.

**Acertos:**

- **(escolhida) Pessoas com saldo.** Uma compra pode ser «de» uma pessoa, a compra inteira ou só
  uma parte; uma entrada pode ser «de» uma pessoa, como pagamento. Saldo = partes das compras −
  pagamentos. Uma transferência paga várias compras de uma vez, que é o caso real.
- Ligar cada transferência às compras (alargar os reembolsos para um crédito → várias despesas):
  obriga a escolher compra a compra e falha quando o valor transferido não bate certo com nenhuma
  combinação.

## Design

### Contas

- `enum class Account { CHECKING, MEAL_CARD }` em `:core`. A coluna `account` em
  `transactions` tem por omissão `CHECKING`, por isso os dados existentes ficam na conta à ordem.
- **Saldo do cartão, calculado:**
  - `balanceAfterCents` continua obrigatório. Nos movimentos do cartão é a soma acumulada desde o
    primeiro movimento, por data e `orderInDay`;
  - depois de cada importação do cartão, os saldos de **todos** os movimentos `MEAL_CARD` são
    recalculados, porque um ficheiro mais antigo pode encher um buraco no meio;
  - se a soma acumulada ficar negativa em algum ponto, os movimentos guardados não começam na
    criação do cartão. O saldo do cartão fica escondido, com a nota «O saldo do cartão precisa do
    extrato completo, desde a criação do cartão».
- A base de dados passa à versão 3. Migração 2→3 testada a partir do `2.json` exportado, como a
  1→2.
- **Saldo:**
  - **Início:** mostra os dois saldos, «Conta à ordem · a 29 nov» e «Cartão refeição · a 28 nov»;
    o do cartão só aparece quando há movimentos do cartão e o saldo é válido;
  - **Análise:** «Saldo ao longo do tempo» tem um seletor «Conta à ordem / Cartão refeição»
    (o primeiro por omissão);
  - cada cálculo de saldo usa só os movimentos de uma conta e nunca soma as duas.
- **Gastos:** resumo do mês, categorias, orçamentos, dicas, recorrentes, dia da semana, pequenos
  gastos e apostas contam as duas contas.
- **Meses completos:** a cobertura dos meses (`isComparable`, para meses parciais ou com
  buracos) usa só os movimentos da conta à ordem quando existem. Assim, um mês coberto só pelo
  cartão não passa por completo.
- `imports` ganha a coluna `account`.
- **Lista de movimentos:**
  - as linhas do cartão mostram um pequeno indicador «Cartão refeição»;
  - o filtro tem «Conta: Todas / Conta à ordem / Cartão refeição»;
  - o detalhe mostra a conta; no cartão, a linha do saldo diz «Saldo depois (calculado)».

### Importar o cartão

- O importador reconhece o formato pelo conteúdo, não pela extensão nem pelo MIME (`.xls` já é
  aceite no seletor e no «Abrir com»):
  - `PK` → `.xlsx` → extrato da conta à ordem, como hoje;
  - `D0 CF 11 E0` → leitor `.xls`.
- O cartão é reconhecido pelo cabeçalho `Data Operação | Data Valor | Descrição | Montante`,
  ignorando acentos e maiúsculas, procurado nas primeiras 30 linhas. Qualquer outra coisa dá
  `UNKNOWN_FORMAT`.
- **Linha do cartão:**
  - `kind`: `PURCHASE` se o montante for negativo; um novo `MEAL_CARD_LOAD` se for positivo;
  - `merchant` = `normalize(descrição)`, sem passar pelo analisador de descrições da conta à
    ordem;
  - `counterparty` nulo;
  - `account` = `MEAL_CARD`.
- **Chave anti-duplicados:**
  `"MC|$data|$dataValor|${descriptionKey(descrição)}|$montante|$n"`, em que `n` é a ordem (0, 1,
  …) da linha entre as linhas iguais desse ficheiro, contando a partir da mais antiga. Reimportar um ficheiro que se sobrepõe dá as
  mesmas chaves; duas compras iguais no mesmo dia continuam a ser duas.
- **Ordem no dia:** a do ficheiro, invertida (o ficheiro vem do mais recente para o mais antigo).
  A ordem por saldo (`DayOrder`) aplica-se só à conta à ordem.
- **Categorias:**
  - as regras aplicam-se às compras do cartão como às outras;
  - um `MEAL_CARD_LOAD` sem regra que o apanhe recebe a categoria de entrada «Subsídio de
    refeição», criada pelo seeder se não existir (tipo `INCOME`).
- **`MEAL_CARD_LOAD` não pode ser ligado a uma despesa**, como `SALARY`.
- O resumo da importação diz a conta: «Cartão refeição: 12 novos, 3 repetidos».

### Acertos

- **Dados:**
  - tabela `people(id, name)`;
  - em `transactions`: `personId` (nulo; FK `SET NULL`) e `personShareCents` (nulo = o montante
    todo).
- **Compra (débito) com pessoa:**
  - a pessoa deve-te a parte, que pode ir de 0 até ao valor da compra;
  - essa parte **não conta como gasto teu**: `spendCents` desconta-a, e o mesmo acontece no
    resumo do mês e nas categorias;
  - a compra mantém a categoria.
- **Entrada (crédito) com pessoa:**
  - é um pagamento dessa pessoa e não conta como rendimento nem abate a gastos;
  - fica fora de «Por ligar» e da secção de reembolsos;
  - um crédito ligado como reembolso não pode ter pessoa, e vice-versa (a interface esconde a
    outra opção).
- **Saldo com a pessoa** = Σ partes das compras − Σ pagamentos, em todo o histórico. Texto:
  - positivo: «A Mãe deve-te 23,40 €»;
  - zero: «Contas certas com a Mãe»;
  - negativo: «Deves 5,00 € à Mãe» (pagou a mais).
- **Marcar:**
  - **Compras:** no detalhe de uma compra, «É de outra pessoa» abre a escolha de pessoa (com
    «Nova pessoa») e um campo «Parte dela», com o valor todo por omissão. Na seleção múltipla,
    a ação «É de…» marca todas as compras selecionadas com o valor todo.
  - **Entradas:** no detalhe de uma entrada que não seja `SALARY` nem `MEAL_CARD_LOAD` (com ou
    sem categoria), «Pagamento de…» escolhe a pessoa.
  - Quando a entrada tem `counterparty`, pergunta como nas regras: «Sempre que vier de X» ou «Só
    esta». «Sempre» grava uma regra de pessoa (tabela `person_rules(counterpartyKey, personId)`),
    aplicada na importação a entradas novas com essa contraparte.
  - «Já não é de ninguém» remove a marca.
- **Ver:**
  - a secção «Acertos» na Análise só aparece quando há pessoas. Mostra uma linha por pessoa com
    o saldo; ao tocar, abre a lista filtrada por essa pessoa, com o chip removível «De: Mãe»;
  - o ecrã da pessoa (o mesmo filtro) mostra no topo o saldo, o total das compras e o total pago;
  - pessoas sem movimentos podem ser apagadas no menu do filtro.
- As dicas não falam de acertos nesta versão.

### Versão

`versionName "0.3.0"`, `versionCode 5`. Notas da release curtas e sem dados reais.

## O que fica para quem constrói

- A forma exata do leitor BIFF8: os registos mínimos são BOF, BOUNDSHEET, SST com CONTINUE,
  LABELSST, LABEL, NUMBER, RK, MULRK, EOF. A primeira folha chega. Os limites de tamanho e de
  ciclos no FAT seguem o espírito do `XlsxReader`.
- O ficheiro de teste: um `.xls` inventado, gerado uma vez (por exemplo com `xlwt` em Python) e
  guardado em `core/src/test/resources`, com lojas e valores inventados, duas linhas iguais e um
  carregamento. Nunca derivado do ficheiro real.
- O desenho visual do indicador de conta e da secção Acertos, seguindo o Material 3 Expressive
  que a app já usa.
- O nome da categoria e a cor: as do seeder.

## Verificação no ficheiro real

Só local, pelo controlador e sem imprimir valores. A importação de um extrato real do cartão tem de
dar 0 inválidos, e uma segunda importação dá 0 novos.
O saldo calculado tem de ser válido (nunca negativo). O utilizador confirma o valor final na app
do banco.
