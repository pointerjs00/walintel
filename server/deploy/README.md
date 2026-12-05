# Servidor da wishlist do WalIntel

O servidor corre em Docker no teu Raspberry Pi e só se vê pela tua rede Tailscale. Tem o seu
próprio contentor Tailscale (nó `walintel`), por isso não mexe no Tailscale que já tens no Pi.
Os dados (lista, preços, código de acesso, cópias diárias) ficam no volume `data`.

## 1. Preparar a Tailscale (uma vez)

Na consola da Tailscale (login.tailscale.com/admin):

1. **DNS**: liga o **MagicDNS**.
2. **DNS**: em **HTTPS Certificates**, carrega em **Enable HTTPS**.
3. **Settings → Keys → Generate auth key**: cria uma chave de autenticação. Só é usada no primeiro
   arranque; o estado fica no volume `ts-state`, por isso os reinícios seguintes não precisam dela
   (não é preciso uma chave reutilizável). Copia-a; só é mostrada uma vez.
4. Depois do primeiro arranque (passo 2): **Machines → walintel → ⋯ → Disable key expiry**. Sem isto o nó
   deixa de se ligar passados cerca de 180 dias.
5. Anota o nome da tua tailnet (algo como `tail1234.ts.net`, em **DNS**).

## 2. Arrancar

No Pi, numa pasta nova (por exemplo `~/walintel`), copia para lá `docker-compose.yml`,
`serve.json` e `.env.example` (renomeia-o para `.env`) e preenche o `.env`:

```
TS_AUTHKEY=tskey-auth-...        # a chave do passo 1
WALINTEL_PUBLIC_URL=https://walintel.tail1234.ts.net   # a tua tailnet
```

Depois:

```
docker compose up -d
```

A imagem é publicada para `linux/arm64`, por isso serve num Raspberry Pi de 64 bits.
Passado um minuto, o nó `walintel` aparece na lista de máquinas da Tailscale (faz agora o passo 4 da secção 1).
Se já existir um dispositivo chamado `walintel`, o novo nó fica `walintel-1` e o endereço muda:
apaga o antigo na consola ou ajusta `WALINTEL_PUBLIC_URL` para corresponder ao nome real.

### Tornar a imagem pública (uma vez)

Os pacotes publicados pelo GitHub Actions começam privados e o `docker compose pull` falharia no Pi.
No GitHub: **Packages → walintel-server → Package settings → Change visibility → Public**.

## 3. Ligar o telemóvel

O servidor escreve nos registos uma ligação de emparelhamento:

```
docker logs walintel-server
```

Procura a linha `Ligação para o telemóvel: walintel://servidor?url=...&token=...`. Abre essa ligação
no telemóvel (que tem de estar na Tailscale) e a app guarda o endereço e o código. Em alternativa,
preenche à mão nas Definições da app o endereço e o código, que vêm nas linhas seguintes
(`Endereço: …` e `Código: …`). Se em vez da ligação aparecer um aviso sobre `WALINTEL_PUBLIC_URL`,
o `.env` não tem o endereço `https://` da tua tailnet: corrige-o e reinicia. Quem tiver esta ligação tem acesso à
tua wishlist: não a partilhes. A ligação (com o código) fica também no histórico de `docker logs`;
se quiseres, roda o código depois de emparelhar (secção 5). O Android só permite uma VPN de cada vez:
se usas outra VPN no telemóvel, desliga-a enquanto usas a wishlist.

## 4. Atualizar

```
docker compose pull && docker compose up -d
```

Os dados mantêm-se no volume `data`.

## 5. Mudar o código de acesso

Se a ligação vazou, ou só queres um código novo:

```
docker exec walintel-server walintel-server new-token
```

O código antigo deixa de valer logo (não é preciso reiniciar). O comando escreve a ligação nova;
abre-a no telemóvel.

## Notas

- O servidor escuta só em `127.0.0.1:8787` dentro da rede do contentor Tailscale; a Tailscale
  publica-o em HTTPS no porto 443 do teu nó (`serve.json`).
- Cópia de segurança diária no volume, em `/data/backups` (ficam as 7 mais recentes).
- O Chromium abre para as pesquisas na Worten e na Rádio Popular (só respondem com browser) e quando o
  pedido simples a uma loja falha, uma página de cada vez. Fica aberto entre pedidos e fecha-se sozinho
  depois de 10 minutos sem uso (volta a abrir no pedido seguinte).

## Lojas que bloqueiam o servidor

As ofertas de lojas que bloqueiam o servidor, como a Worten (que agora também o bloqueia), a FNAC e
a Darty, mostram na app um botão **Atualizar**. A página abre dentro da app, o preço é lido no
telemóvel e enviado ao servidor. Para encontrar o produto nessas lojas, usa **Procurar no telemóvel**
na página do produto. Se a verificação da loja não aparecer dentro da app, usa **Abrir no Chrome** e
depois partilha o link do produto com o WalIntel enquanto **Procurar noutras lojas** estiver aberto.

Uma vez por semana o servidor volta a tentar ler essas ofertas sozinho; se conseguir, deixam de
precisar do telemóvel.

A app 0.8.0 precisa do servidor 0.8.0: atualiza o servidor primeiro, como na secção 4. Com um
servidor antigo, **Atualizar preços** e **Procurar no telemóvel** não abrem nenhuma página e
mostram «Versão do servidor incompatível — atualiza o servidor». Ao contrário, enquanto o telemóvel
não for atualizado, a app 0.7.0 com o servidor 0.8.0 mostra «Versão do servidor incompatível —
atualiza a app» em **Atualizar preços** e em **Testar ligação**.
