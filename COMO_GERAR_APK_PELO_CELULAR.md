# PNG Flutuante — gerar APK pelo celular

O workflow está configurado para o projeto na raiz deste repositório.

## Passos
1. No GitHub, abra o seu repositório.
2. Envie o conteúdo desta pasta mantendo a pasta `.github` (incluindo `.github/workflows/main.yml`) e a pasta `app` na raiz do repositório. A estrutura esperada é:
   - `.github/workflows/main.yml`
   - `app/`
   - `build.gradle.kts`
   - `settings.gradle.kts`
3. O workflow compila a pasta `app` diretamente na raiz do repositório.
4. Abra Actions > Build Android APK > Run workflow.
5. Aguarde a execução terminar. Abra a execução concluída e baixe o artefato `PNG-Flutuante-APK`.
6. Extraia o ZIP baixado e instale `app-debug.apk` no Android.

A compilação usa Java 17, Gradle 8.9 e Android SDK 35. O APK é debug, para teste/instalação manual; não é um pacote assinado para Play Store.
