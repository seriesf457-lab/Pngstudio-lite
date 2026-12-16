# PNG Flutuante

App Android (Kotlin) com:

- **Janela flutuante com fundo transparente** sobre qualquer app.
- **Pulinho quando você fala** (e continua pulando enquanto fala).
- **Toque no PNG** abre uma barra com as suas expressões para trocar na hora.
- **Chamada com amigos**: cada um vê os PNGs dos outros flutuando, pulando quando a pessoa fala, e a voz passa pelo próprio app.

Precisa de Android 10 ou mais novo (API 29+).

## Como instalar (sem experiência)

1. Instale o **Android Studio** (developer.android.com/studio).
2. Abra a pasta `PngTuberFlutuante` (File > Open). Espere o "Gradle sync" terminar (baixa tudo sozinho).
3. No celular: Configurações > Sobre o telefone > toque 7 vezes em "Número da versão" > volte e ative **Depuração USB** em "Opções do desenvolvedor".
4. Conecte o cabo USB, aceite o aviso no celular e clique no botão verde **Run** do Android Studio.
5. Para mandar o app para amigos: Build > Build Bundle(s) / APK(s) > Build APK(s). Eles instalam o `.apk` (precisam permitir "fontes desconhecidas").

## Como usar sozinho (para gravar vídeo)

1. Abra o app, adicione suas expressões (PNG com fundo transparente, até 8).
2. Toque em **Iniciar PNG flutuante** e aceite as permissões (sobrepor a outros apps, microfone, notificações).
3. Abra o gravador de tela do Android: o PNG aparece no vídeo.
4. Arraste o PNG para onde quiser. Toque nele para trocar de expressão.
5. Para parar: botão "Parar" na notificação.

**Microfone na gravação:** em alguns celulares o gravador de tela e o app não podem usar o microfone ao mesmo tempo. Se o PNG parar de reagir ou sua voz sumir do vídeo, grave o áudio com "sem áudio" no gravador e junte depois, ou teste outro gravador.

## Como fazer a chamada com amigos

Todos precisam do app e da mesma conta de servidor (grátis para grupos pequenos):

1. Crie conta em **livekit.io** e um projeto (Cloud).
2. Em Settings > Keys, copie: **URL** (começa com `wss://`), **API Key** e **API Secret**.
3. Passe esses três dados para os amigos e combinem um **nome de sala** (qualquer palavra).
4. Cada um coloca os dados na seção "Chamada com amigos", escreve o seu nome e toca em **Entrar na chamada**.

Os PNGs dos amigos aparecem flutuando (arraste cada um). Quando alguém troca de expressão, os outros veem a troca.

**Segurança:** o token de acesso é gerado dentro do celular, então o API Secret fica salvo em cada aparelho. Tudo bem entre amigos de confiança. Para publicar o app para estranhos, o token deve ser gerado por um servidor.

## Limites conhecidos

- Só Android (o iPhone não permite janelas flutuantes).
- Em chamada, quem detecta a fala é o servidor do LiveKit, então o pulinho tem um pequeno atraso (uma fração de segundo). Sozinho, a reação é imediata.
- Em chamada, o microfone é do LiveKit; a sensibilidade do app só vale no modo sozinho.
- O tamanho do PNG vale na próxima vez que iniciar.

## Aviso

O código foi escrito sem poder compilar aqui. As chamadas do LiveKit (versão 2.26.1) foram conferidas na documentação oficial, mas pode aparecer algum erro pequeno de compilação no Android Studio. Se aparecer, copie a mensagem e me envie que eu corrijo.

## Estrutura

- `MainActivity.kt` — tela principal
- `OverlayService.kt` — janelas flutuantes, menu de expressões, detecção de voz e chamada
- `AvatarView.kt` — desenho do PNG transparente e o pulinho
- `ExpressionStore.kt` — guarda as expressões
- `LiveKitToken.kt` — gera o token de acesso
