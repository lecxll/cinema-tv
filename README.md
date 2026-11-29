# Cinema — interface para a TV LG + comando no Android

Duas apps gratuitas para a LG 50NU800B6LC (webOS 26), com o código aqui no GitHub:

| | O que é | Onde fica |
|---|---|---|
| **Cinema** (`tv-app/`) | Ecrã inicial escuro e cinematográfico, com atalhos para streaming e televisão, feito para o comando LG | Na TV |
| **Cinema Remote** (`android-remote/`) | Comando no telemóvel: setas, touchpad, volume pelos botões do telemóvel, teclado, apps, ligar/desligar | No Android |

O GitHub compila as duas sozinho. Tu só descarregas e instalas. Custo: zero.

---

## 1. Pôr o projeto no GitHub (10 min)

1. Cria uma conta em [github.com](https://github.com) (se ainda não tiveres).
2. Cria um repositório novo chamado `cinema-tv` (pode ser privado).
3. Envia todos os ficheiros desta pasta (incluindo a pasta escondida `.github`). O mais simples é usar o [GitHub Desktop](https://desktop.github.com): *File → Add local repository*, depois *Publish*.
4. No repositório, abre o separador **Actions**. Se pedir, carrega em *Enable workflows*. O workflow **Compilar apps** corre sozinho (cerca de 5 min).
5. No fim, aparece em **Releases → Última versão** o `CinemaRemote.apk` (Android) e o `pt.cinema.home_2.2.0_all.ipk` (TV).

## 2. Instalar a app na TV

### 2.1 Ativar o Modo Programador (uma vez)
1. Cria uma conta gratuita em [webostv.developer.lge.com](https://webostv.developer.lge.com) (canto superior direito → *Sign in* → criar conta).
2. Na TV, abre a **LG Content Store**, procura **Developer Mode** e instala.
3. Abre a app *Developer Mode*, entra com a conta da LG, liga **Dev Mode Status** (a TV reinicia) e depois liga **Key Server**.
4. Aponta o IP e a *passphrase* que a app mostra.

### 2.2 Instalar o Cinema
1. No computador, instala o **webOS Dev Manager** (gratuito): [github.com/webosbrew/dev-manager-desktop/releases](https://github.com/webosbrew/dev-manager-desktop/releases).
2. Adiciona a TV: *Add device* → IP da TV → *passphrase* do passo anterior.
3. Separador **Apps → Install** → escolhe o ficheiro `.ipk` que descarregaste da release.
4. Na TV aparece a app **Cinema** na barra de apps. Move-a para a primeira posição (mantém OK premido em cima dela → mover).

### 2.3 Renovação automática (para a app não desaparecer)
A sessão do Modo Programador dura cerca de 1000 horas. Quando expira, a LG apaga as apps instaladas. O workflow `renew-devmode.yml` renova-a todos os dias:

1. No webOS Dev Manager, abre **Info → Dev Mode → Renew Automatically…** e copia o *token* que aparece. Em alternativa, num terminal com as [ferramentas webOS](https://www.npmjs.com/package/@webos-tools/cli):
   `ares-novacom --device tv --run "cat /var/luna/preferences/devmode_enabled"`
2. No GitHub: **Settings → Secrets and variables → Actions → New repository secret**
   Nome: `LG_DEVMODE_TOKEN`, valor: o token.
3. Em **Actions → Renovar Modo Programador → Run workflow**, testa uma vez.

> O GitHub desliga workflows agendados em repositórios sem atividade há 60 dias e avisa por email. Se receberes esse email, entra em **Actions** e volta a ativá-lo.

## 3. Instalar o comando no Android

1. No telemóvel, abre a página **Releases** do teu repositório e descarrega `CinemaRemote.apk`.
2. Abre o ficheiro. O Android pede para permitir instalar apps desta fonte: aceita.
3. Abre o **Cinema Remote** com a TV ligada e o telemóvel no mesmo Wi-Fi.
4. Toca em **Procurar TV** (ou escreve o IP) e, na TV, **aceita o pedido** que aparece.

O que a app faz (um só ecrã):
- **Atalhos**: as mesmas categorias e cores da TV. Toca num atalho e ele abre na TV (app ou site).
- **Volume**: botões − e + em baixo (mantém premido para repetir) e, ao meio, o botão para cortar o som. Os botões de volume do telemóvel também mudam o volume da TV.
- **⏻**: desliga a TV. Para a **ligar** pelo telemóvel, ativa nas definições da TV a opção para ligar pela rede (*Ligar através de Wi-Fi*, *Ligar com aplicação móvel*…). O telemóvel aprende o endereço da TV na primeira ligação.
- **Rato · Teclado · Rato + Teclado**: três botões sempre visíveis ao lado do ⏻. O rato abre sozinho quando a TV abre um site e o teclado abre sozinho quando clicas num campo na TV; se não abrirem, usa os botões. Tocar outra vez no botão ativo volta aos atalhos. Touchpad: um dedo move, um toque clica, dois dedos ↑↓ deslizam, dois toques = ecrã inteiro. Teclado: um endereço (ex.: rtp.pt) abre-se com **Abrir**; texto vai para o campo selecionado e **Enviar** confirma.
- **Páginas de atalhos**: se não couberem no ecrã, desliza para a esquerda para a página seguinte e para a direita para voltar; os pontinhos mostram a página.
- Os atalhos vêm do `tv-app/config.json` do GitHub: quando o mudas lá, o telemóvel atualiza-se ao abrir.

Dica: no router, reserva um IP fixo para a TV (*DHCP reservation*), para o comando a encontrar sempre no mesmo endereço.

## 4. Usar e mudar os atalhos

O ecrã tem o **menu de categorias à esquerda** e a **grelha de atalhos à direita**. Tudo funciona só com as setas e o OK; o ponteiro do Magic Remote é opcional.

| Tecla | Ação |
|---|---|
| ↑ ↓ no menu | Muda de categoria (dá a volta: ↑ no topo vai para o fim) |
| → / OK no menu | Entra na grelha, no último atalho que usaste nessa categoria |
| Setas na grelha | Andam pelos atalhos (as bordas dão a volta; ← na 1.ª coluna volta ao menu) |
| OK | Abre o atalho |
| **OK durante 1 s** | **Editar**: mover, mudar de categoria, favorito, cor, nome, esconder, remover |
| VOLTAR | Na grelha volta ao menu; no menu, 2× sai. Logo depois de remover, desfaz |

Chegar a qualquer atalho leva no máximo 8 setas (5 em média).

**Acrescentar atalhos**
- **Na TV:** o último cartão de cada categoria é **+ Adicionar**, com três separadores:
  - **Apps da TV:** apps instaladas que ainda não estão no Cinema. As instaladas há pouco aparecem primeiro, marcadas **NOVA**, e o cartão Adicionar avisa quantas há.
  - **Endereço web:** escreves o endereço com o teclado da TV.
  - **Sugestões:** serviços do `tv-app/catalog.json`.
- **No telemóvel (mais fácil):** em **Atalhos do Cinema**, colas o endereço, escolhes a categoria e carregas em **Enviar para a TV**. Na lista de apps da TV, mantém o dedo numa app e escolhe **Pôr no Cinema**. Os atalhos enviados podem ser removidos da mesma lista.
- **Serviços novos no futuro:** acrescenta-os ao `tv-app/catalog.json` no GitHub e preenche `tv-app/js/settings.js` com o endereço "raw" desse ficheiro. A TV mostra-os em Sugestões sem reinstalar.

**Ícones:** as apps usam o ícone que a própria TV tem. Os sites usam o ícone oficial do site. Se nenhum carregar, o cartão mostra as iniciais.

**Cores:** cada cartão recebe uma cor da roda de 12 cores. Os cartões lado a lado ficam com cores opostas, e o texto passa a branco ou escuro automaticamente para se ler sempre.

Os atalhos ficam guardados na TV. O `tv-app/config.json` só define a lista inicial; a lista de canais legais está em [CANAIS.md](CANAIS.md).

## 5. Testes automáticos

Em `tests/` estão os testes que verificam a app da TV num browser: 28 verificações de navegação, abrir apps e sites, editar, adicionar, pedidos do telemóvel, guardar e contraste. Para os correr:
```
cd tv-app && python3 -m http.server 8765 &
pip install playwright && playwright install chromium
python3 tests/tv_test.py
```

## Limitações a saber

- **Arranque automático:** sem *root*, a LG não deixa substituir o ecrã inicial. A app Cinema fica em primeiro na barra de apps. O projeto [clean-your-tv-lg-webos](https://github.com/Razdva122/clean-your-tv-lg-webos) consegue que o botão Home abra um launcher próprio sem root. Pode servir de inspiração, mas não está testado nesta TV.
- **Sincronização:** o que mudas na TV não volta para o telemóvel. O telemóvel só sabe os atalhos que enviou.
- **webOS 27 (futuro):** a LG vai exigir a declaração de permissões. Se a app deixar de abrir outras apps depois dessa atualização, acrescenta ao `tv-app/appinfo.json`:
  `"requiredACG": ["application.launcher", "application.query"]`
- **Certificado:** a TV usa um certificado próprio. O comando aceita-o porque só se liga ao endereço da tua rede que escolheste.
- A chave `android-remote/app/cinema-debug.keystore` serve só para cada nova versão do APK se instalar por cima da anterior. É de uso pessoal; não a uses para publicar apps.

## Créditos
- Protocolo de controlo baseado em [lgtv2](https://github.com/hobbyquaker/lgtv2) (MIT), de onde vem o `pairing.json`.
- Comunidade [webOS Homebrew](https://github.com/webosbrew).

## Organizar os atalhos (v2.5)

- **Estrela** no canto de cada cartão: acesa = está nos Favoritos; toca outra vez para tirar.
- **Toque longo e arrasta** para mudar a ordem, em qualquer categoria. Encosta o cartão à borda para o passar para a página seguinte ou anterior.
- As estrelas e a ordem ficam no telemóvel e seguem para a TV da próxima vez que o Cinema estiver aberto na TV (assim nunca interrompe o que estás a ver).
- **Premir 4 segundos** (sem mexer) num cartão: a estrela passa a caixote do lixo; toca no caixote e o cartão vai para a **Reciclagem**. Lá dentro, toca em ↺ para o recuperar.
- **Arrastar para cima**, para uma categoria: o cartão muda para essa categoria (para ★ Favoritos junta-o aos favoritos).
- Categorias: Favoritos · Subscrições · Sem subscrições · Canais PT (TDT) · Apps PT · Sistema.
