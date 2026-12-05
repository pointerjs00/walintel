# WalIntel — design: redesenho da estrutura e navegação (0.5.0)

Aprovado na conversa de 2026-12-05, a partir de 15 mockups (3 direções × 5 ecrãs) e de uma
pesquisa sobre apps de finanças populares. A escolha foi uma mistura por ecrã, descrita abaixo.

## Porquê

A app já faz muito, mas cada ecrã cresceu por acumulação: o Início é uma coluna longa de
cartões, a Análise é uma lista de dez secções, e o detalhe de um movimento mostra todos os
campos do extrato com o mesmo peso. O redesenho:
- arruma a informação por prioridade;
- leva de cada número à ação que ele pede;
- segue as regras atuais do Material 3 Expressive.

Referências: Copilot Money (calma, fila «para rever»), Monarch (densidade), Monzo (cartões de
destaque no Início) e Revolut 10 (menos separadores, Início mais simples).

## Objetivos, não-objetivos, anti-objetivos

- **Objetivos**
  - **Navegação:** barra de navegação normal com 3 separadores, com rótulos sempre visíveis.
  - **Início:**
    - responde primeiro a «quanto tenho?», com o saldo de cada conta;
    - a seguir, «como vai o mês?», com o gasto e o ritmo;
    - a seguir, «o que tenho de fazer?», com a fila «Para rever».
  - **Análise:** passa a ser uma vista geral com entradas para páginas de detalhe, em vez de
    uma lista com dez secções.
  - **Detalhe do movimento:**
    - o essencial à vista;
    - a regra ativa;
    - o histórico nessa loja;
    - a divisão ou o reembolso.
  - **Categoria:**
    - mostra o ritmo do mês e uma projeção do fim do mês;
    - compara com o orçamento, ou com a média se não houver orçamento;
    - mostra as lojas onde mais se gasta.
  - **Temas:** os dois continuam completos. O escuro é o predefinido.
- **Não-objetivos**
  - **Funções:** nenhuma nova além das que os ecrãs pedem. Fora deste trabalho ficam a wishlist,
    os investimentos e as importações automáticas.
  - **Mudar sem razão do ecrã:**
    - as Definições;
    - o resumo mensal (recap);
    - o ecrã de bloqueio;
    - a folha de importação;
    - os ecrãs de categorias, regras e importações.
  - **Base de dados:** sem alterações ao esquema.
- **Anti-objetivos**
  - **Perder funções:**
    - tudo o que a Análise mostra hoje continua acessível, quando muito um toque mais longe;
    - tudo o que o detalhe permite hoje continua possível: nota, repor a categoria automática,
      reembolso, pessoa, perguntas de regra.
  - **Esconder o saldo** atrás de um toque.
  - **Duas formas diferentes de fazer a mesma coisa** em sítios diferentes, por exemplo dois
    filtros de «por classificar» que não coincidem.
  - **Regredir:** acessibilidade (rótulos, áreas de toque de 48 dp, TalkBack) e os testes de
    capturas.

## Abordagens consideradas

- **A · Calma.** Evoluir o design atual com mais espaço e a barra flutuante com um botão de
  importar.
- **B · Painel.** Ao estilo do Copilot: barra clássica, fila «Para rever», anéis de orçamento e
  listas densas.
- **C · Feed.** Ao estilo do Monzo: tema claro, saldo ao centro, cartões de destaque e
  movimentos por dia.

**Escolhida: uma mistura por ecrã.**

| Ecrã | Base | Peças de outras direções |
|---|---|---|
| Navegação | B, com 3 separadores (sem Orçamentos) | — |
| Início | B | saldos da C, cartões de destaque da C |
| Movimentos | A | — |
| Detalhe | A, em painel | regra e histórico da B, divisão e reembolso da C |
| Análise | A | um cartão de destaque da C |
| Categoria | B, com ritmo e projeção | lojas da A |

Razões:
- A barra flutuante só compensava com importações diárias, e o Material 3 desaconselha
  juntá-la a uma barra de navegação.
- Os orçamentos não justificam um separador.
- O calendário da C acrescenta pouco a movimentos que chegam em lote.
- As abas da B escondem informação.
- A C sozinha conta bem uma história, mas não deixa explorar os números.

**Orçamentos.** Continuam opcionais por categoria (já existem). Numa categoria sem orçamento,
a referência é a média dos meses anteriores.

## O que muda, ecrã a ecrã

### Navegação

- **Barra.** O `WalIntelNavBar` (barra flutuante em pílula) dá lugar à `NavigationBar` do
  Material 3: curta, opaca e presa ao fundo. Tem Início · Movimentos · Análise, com ícone e
  rótulo sempre visíveis e o ícone preenchido no separador ativo.
- **Comportamento.** Igual ao de hoje:
  - o Início fica sempre na base;
  - escolher um separador substitui o anterior;
  - a barra esconde-se nos ecrãs que não são separadores.
- **Margens.** Como a barra deixa de flutuar, os ecrãs deixam de precisar de reservar espaço
  para conteúdo que passava por baixo dela. O `contentPadding` passa a ser só o da barra e o das
  barras do sistema.
- **Definições.** Abrem só pelo ícone no topo do Início. O ícone sai da Análise.
- **Importar.**
  - Fica uma ação no cartão «Para rever» do Início.
  - Fica um botão de ícone no cabeçalho dos Movimentos, que substitui o botão «+ Importar».
  - Continua a abrir por «Abrir com».

### Início

O mês continua a mudar no cabeçalho, como hoje. De cima para baixo:

1. **Cabeçalho.** Mês com setas e o ícone das Definições, como hoje.
2. **Saldos.**
   - Um cartão compacto com o saldo da conta à ordem em destaque e, ao lado, o do cartão
     refeição, se existir. Por baixo, «a DD mmm».
   - O saldo continua sempre visível.
   - Fica menor do que o atual (deixa de ocupar o ecrã) para o mês ganhar destaque.
3. **Cartão do mês** (hero).
   - «Gastaste» com o valor grande e, ao lado, a comparação com o mês anterior até ao mesmo
     dia, como já existe no «Ritmo do mês».
   - O gráfico de ritmo atual (`PaceChart`).
   - Por baixo, numa linha: «Entrou X · Sobrou Y».
   - Os três mosaicos Entrou/Saiu/Sobrou deixam de existir como mosaicos.
4. **Para rever.** Só aparece se houver alguma coisa, ou como ponto de importação.
   - Linhas: «N por classificar» (o filtro atual de por classificar) e «N entradas por ligar»
     (`toLinkFilter` do mês).
   - Cada linha leva à lista dos Movimentos com esse filtro.
   - O cabeçalho do cartão tem o botão «Importar extrato».
   - Sem nada por rever, o cartão encolhe para uma linha «Tudo revisto · último extrato a
     DD mmm», com o mesmo botão.
   - Substitui o chip «N por classificar».
5. **Destaques.** Uma fila horizontal de 1 a 3 cartões de cores suaves (estilo C):
   - a dica do Início (a de hoje);
   - um cartão por pessoa com saldo em aberto, por exemplo «A Mãe deve-te 23,40 €», que abre a
     página Acertos da Análise.
   - Sem nada para mostrar, a fila não aparece.
6. **Categorias.**
   - Grelha 2×2 com as 4 categorias de despesa com mais gasto no mês.
   - Cada uma tem um anel:
     - **com orçamento:** % do orçamento, com a cor de aviso a partir de 85% e a de excesso
       acima de 100%;
     - **sem orçamento:** a parte do gasto total do mês, numa cor neutra.
   - «Ver todas (N)» expande a lista completa em barras, como hoje, logo por baixo.
   - Tocar numa categoria abre o seu detalhe, como hoje.
7. **Recentes.** Os 3 últimos movimentos do mês e «Ver todos», que abre os Movimentos filtrados
   ao mês. Tocar num movimento abre o detalhe.

Os estados atuais (sem dados, mês vazio, falha) mantêm-se.

### Movimentos

Já está perto da direção A. Muda:
- **Cabeçalho.** Título e botão de ícone «Importar extrato».
- **Grupos por dia.** O cabeçalho do dia (com o total) fica fora do cartão. Os movimentos do
  dia ficam dentro de um cartão de cantos arredondados, com separadores finos.
- **Movimento por classificar.** Avatar com contorno tracejado e «Por classificar» na cor de
  aviso.
- **Cartão refeição.** Movimentos desta conta mostram uma pequena etiqueta «Cartão refeição» ao
  lado da categoria.
- **Mantém-se:** filtros, pesquisa, seleção múltipla e a posição no dia (`focusDay`).

### Detalhe do movimento (painel)

Continua um painel que sobe do fundo e pode expandir. De cima para baixo:

1. **Cabeçalho.** Avatar da categoria, valor grande, nome da loja, «dia · conta».
2. **Cartão essencial.**
   - Categoria: chip tocável que abre o seletor, como hoje, mais «Escolhida por ti · Repor
     automática» quando se aplica.
   - Saldo depois.
   - Descrição no extrato.
   - «Mais detalhes» expande o resto: tipo, beneficiário, referência e o que mais existe hoje.
3. **Regra ativa.** Quando a categoria veio de uma regra: «Regra: «texto» → Categoria», com
   «Editar», que abre o editor dessa regra nas Regras.
4. **Nesta loja.** Barras pequenas com o gasto por mês nos últimos 6 meses nos movimentos com o
   mesmo nome de loja, mais «N× este mês · total». Só aparece com movimentos em pelo menos
   2 meses.
5. **Divisão e reembolso.** Quando existem (`RefundInfo`/`PersonInfo`):
   - uma barra dividida «a tua parte / Pessoa»;
   - uma cronologia: pagaste → entradas ligadas → falta receber.
   - Substitui a apresentação atual da secção de reembolso e da secção de pessoa, sem perder
     ações: desligar, mudar parte e limpar.
6. **Ações** em lista:
   - Mudar categoria;
   - Ligar a uma despesa (só em entradas);
   - É de outra pessoa;
   - Ver todos nesta loja (abre os Movimentos com a pesquisa pelo nome da loja).
7. **Nota**, como hoje.

As perguntas atuais (regra, pessoa, reembolso) e os seus diálogos mantêm-se.

### Análise

- **Cabeçalho.** Mês com setas, sem as Definições.
- **Vista geral**, de cima para baixo:
  1. **Resumo do mês.** Entrou / Saiu / Sobrou e as barras dos últimos 6 meses (o
     `MonthsSection` atual; tocar num mês muda o mês).
  2. **Destaque.** A primeira dica do mês num cartão de destaque, com «Ver todas (N)» se houver
     mais. Esse link abre a página Dicas.
  3. **Grelha 2×2 de entradas**, cada uma com ícone, título e uma linha de resumo:
     - **Gastos.** Abre lojas, pequenas despesas e dia da semana. Resumo: a categoria com mais
       gasto e o valor.
     - **Fixos.** Abre os custos fixos. Resumo: «X €/mês · N ativos».
     - **Acertos.** Abre os saldos com pessoas e os reembolsos por ligar. Resumo: o maior saldo
       em aberto, ou «Tudo acertado».
     - **Saldo.** Abre a evolução do saldo e as apostas, se existirem. Resumo: o saldo no fim
       do mês.
     - Uma entrada sem conteúdo nesse mês fica visível, com o resumo «Sem dados neste mês».
  4. **Recap.** O link do resumo mensal e o cartão de permissão, como hoje, no fim.
- **Páginas de detalhe.** Cada página é um ecrã empilhado (com voltar) que mostra as secções
  atuais dessa área, com os mesmos componentes e na mesma ordem relativa de hoje, para o mesmo
  mês.

### Categoria

- **Cabeçalho.** Voltar, nome e o botão «Orçamento», que abre o `BudgetSheet` atual (só em
  categorias de despesa).
- **Hero.**
  - **Com orçamento:**
    - anel com % usado e «gasto / limite» dentro;
    - ao lado: Disponível (ou «Passaste X» na cor de excesso), «Por dia até ao fim» (só no
      mês corrente) e Média de 6 meses.
  - **Sem orçamento:** o valor do mês grande, e ao lado a média e a diferença para a média.
- **Ritmo do mês.**
  - O gasto acumulado da categoria por dia, comparado com o mês anterior.
  - Linha de referência: o orçamento ou, sem ele, a média.
  - No mês corrente, a partir do dia 5, uma projeção tracejada até ao fim do mês e o texto
    «Vais acabar em ~X €».
- **Onde mais gastas.** As 3 lojas com mais gasto nesta categoria e neste mês, com o número de
  vezes e o total.
- **Movimentos**, como hoje, com «Ver todos em Movimentos».
- As barras dos 6 meses saem deste ecrã. A média continua no hero.
- Categorias de rendimento e neutras mostram o hero sem anel e sem projeção.

## Regras de cálculo novas

- **Projeção do fim do mês** (categoria):
  - fórmula: `gasto_até_hoje / dia_de_hoje × dias_do_mês`, arredondada ao euro;
  - só no mês do último movimento e só a partir do dia 5;
  - o «hoje» é o último dia com dados (o `lastDay` atual), não o relógio.
- **Por dia até ao fim:** `(limite − gasto) / dias_que_faltam`. Não aparece se o limite já
  foi ultrapassado ou se faltam 0 dias.
- **Nesta loja:** agrupar pelo mesmo nome de loja que a secção Lojas da Análise usa. Somam-se só
  as saídas, que é o mesmo critério das Lojas.
- **Anel sem orçamento:** a parte do gasto do mês da categoria no gasto total de despesas do mês.
- **Saldo com pessoas no Início:** o mesmo que a Análise já calcula (`people`), mostrando só os
  saldos diferentes de zero, os maiores primeiro, até 2.

## Aspeto

- **Paleta e tipos.** Ficam a paleta e os tipos atuais (Space Grotesk nos números, Inter no
  texto, roxo principal). Nos mockups, os cartões de destaque usam cores suaves. Em tema escuro
  são versões escuras das mesmas famílias: âmbar, verde, ciano e roxo.
- **Componentes novos** em `ui/components`, todos com claro e escuro e no catálogo de design:
  - anel de progresso;
  - cartão de destaque;
  - grelha de entradas;
  - barras pequenas.
- **Animações.** As de entrada (`entrance`) mantêm-se.

## O que fica para quem constrói

- Medidas finas, espaçamentos e as cores exatas de cada família de destaque em tema escuro,
  desde que o contraste do texto seja de pelo menos 4,5:1.
- Como passar dados novos aos ecrãs: estender os ViewModels atuais ou criar casos de uso, desde
  que os cálculos novos tenham testes unitários.
- O nome técnico das rotas novas.

## Escolhas minhas (a confirmar na leitura)

- **Definições** só pelo Início.
- **«Rendimento»** dos mockups dá lugar a **«Saldo»** na grelha da Análise, porque não há
  secção de rendimento. Assim ficam todas as secções atuais com casa.
- **Barras dos 6 meses** saem da Categoria, porque o hero tem a média e o ritmo conta o mês.
- **Projeção** só a partir do dia 5, para não extrapolar a partir de 1 ou 2 dias.
- **«Ver todos nesta loja»** usa a pesquisa de texto atual com o nome da loja, sem um filtro novo.
