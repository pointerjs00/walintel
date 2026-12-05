# Procurar no telemóvel as lojas que bloqueiam o servidor — desenho

Aprovado pelo utilizador a 2026-12-05 («Sim, avança» ao desenho resumido na conversa). Versão 0.8.0.

## Porquê

A 0.7.0 lê no telemóvel o preço de ofertas que já existem, mas encontrar o produto na FNAC, na
Darty, na PCDiga e agora na Worten (que passou a mostrar página de desafio ao Pi) obriga a copiar e
colar links. O utilizador quer que essas lojas apareçam com preço sem esse trabalho. O servidor não
pode pesquisar nelas; o telemóvel pode, com o utilizador a ver e a escolher.

## Objetivos

1. No ecrã do produto, «Procurar no telemóvel» abre, uma loja de cada vez, a pesquisa dessa loja no
   browser interno (o mesmo `WebView` visível da 0.7.0), com o nome do produto.
2. O utilizador toca no produto certo; quando abre uma página com preço legível, a app mostra
   «Adicionar esta oferta?» com o nome e o preço. «Adicionar» guarda a oferta já com preço (leitura
   `PHONE`) e passa à loja seguinte; «Não é este» esconde o cartão até a página mudar.
3. «Seguinte» passa à loja seguinte sem adicionar. No fim, resumo.

## Não-objetivos e anti-objetivos

- As regras da 0.7.0 mantêm-se: só à vista, só depois de um toque, sem disfarce, nada em segundo
  plano (o browser pausa e não lê quando a app não está à frente).
- A app **não lê a lista de resultados** (é diferente em cada loja e não a consigo ver daqui): só lê
  a página de produto em que o utilizador tocou, com o extrator que já existe.
- Não se adicionam lojas que o servidor já pesquisa bem.

## Abordagens consideradas

- **A. Ler os resultados da pesquisa e propor o melhor (rejeitada):** precisa de regras por loja para
  páginas que não consigo obter daqui (bloqueiam-me); partiria sem aviso.
- **B. O utilizador escolhe, a app lê a página de produto (escolhida):** usa só o extrator genérico
  que já funciona; o utilizador confirma sempre.
- **C. Abrir a página inicial da loja e o utilizador pesquisa (fallback dentro de B):** quando o
  endereço de pesquisa de uma loja não é conhecido ou deixa de funcionar.

## Desenho

### Lojas e pesquisa (`:core`)

- Lojas da pesquisa no telemóvel, por esta ordem: **Worten, FNAC, Darty, PCDiga**.
- Endereço de pesquisa por loja (`phoneSearchUrl(store, query)`):
  - Worten: `https://www.worten.pt/search?query=<q>` (o mesmo do adaptador do servidor);
  - FNAC: `https://www.fnac.pt/SearchResult/ResultList.aspx?Search=<q>` (_não verificado_);
  - Darty: `https://www.darty.pt/` e PCDiga: `https://www.pcdiga.com/` (página inicial; endereço de
    pesquisa desconhecido).
- _Decisão minha:_ a pesquisa é a marca + nome do produto (o EAN não funciona em todas as lojas).
- Ao abrir cada loja, a pesquisa é **copiada para a área de transferência**, com a dica «Pesquisa
  copiada: %s»: se o endereço de pesquisa falhar, cola-se na caixa da loja.
- Lojas a mostrar = as quatro, menos as que já têm oferta não rejeitada neste produto.

### Servidor

- `POST /api/v1/products/{id}/offers/phone` com `PhoneReadRequest`:
  - produto inexistente → 404; preço ≤ 0 → 400;
  - `matchProduct` = `DIFFERENT` → 422 «Esta página é de outro produto», nada gravado;
  - já existe oferta com o mesmo URL canónico: não rejeitada → grava a leitura nela e responde 200
    com ela; rejeitada → 409 «Já disseste que esta oferta não é o mesmo produto»;
  - senão cria a oferta (`url` = `finalUrl`, loja pelo domínio, origem `ORIGIN`, `CONFIRMED`, porque
    foi o utilizador que a escolheu), grava a leitura `PHONE` e responde 201.
- `API_VERSION = 3` (pedido novo); a verificação `/info` da 0.7.0 diz «atualiza o servidor».

### App

- Botão «Procurar no telemóvel» no ecrã do produto (junto de «Adicionar outra loja»), escondido se
  não houver lojas por procurar.
- Ecrã «Procurar noutras lojas»: verificação do servidor como na 0.7.0; topo «%1$s · %2$d de %3$d»
  (loja, posição, total) e dica «Toca no produto certo. Quando abrir, eu leio o preço.»;
  botão «Seguinte».
- Leitura: ao terminar de carregar e de 1,5 s em 1,5 s, `PhonePageReader.read`; desafio → a faixa
  da 0.7.0; com preço → cartão «Adicionar esta oferta?» / «%1$s · %2$s» / «Adicionar» / «Não é
  este». Não há limite de 20 s (o utilizador está a navegar).
- Erros: 422 → «Esta página é de outro produto» (cartão fecha, continua na mesma loja); 409 → a
  mensagem do servidor; sem ligação → «Sem ligação ao servidor» com «Tentar outra vez».
- Fim: «1 loja adicionada» / «%d lojas adicionadas» ou «Nenhuma loja adicionada», «Fechar».
  Sem lojas por procurar: «Já tens todas estas lojas».
- _Decisão minha:_ um só botão «Seguinte» em vez de «Saltar loja» e «Não está aqui» (fazem o mesmo).

## Riscos

- Os endereços de pesquisa da FNAC (não verificado), Darty e PCDiga (desconhecidos) só se confirmam
  no telemóvel; o fallback é colar a pesquisa copiada.
- Algumas páginas de resultados podem ter dados de produto legíveis; o cartão aparece e o utilizador
  diz «Não é este»; o servidor recusa outro produto quando há códigos.
