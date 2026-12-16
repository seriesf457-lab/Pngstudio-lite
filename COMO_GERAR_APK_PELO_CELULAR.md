# PNG Flutuante — gerar APK pelo celular

O workflow está configurado para o projeto nesta pasta `PngTuberFlutuante`.

## Passos
1. No GitHub, abra o seu repositório.
2. Envie o conteúdo desta pasta mantendo a pasta `.github` (incluindo `.github/workflows/android.yml`) e a pasta `app` na raiz do repositório. A estrutura esperada é:
   - `.github/workflows/android.yml`
   - `app/`
   - `build.gradle.kts`
   - `settings.gradle.kts`
   - `gradle/`
3. Se você já enviou a pasta `PngTuberFlutuante` como uma subpasta, use o arquivo `android.yml` e mantenha o workflow na raiz do repositório; ele já compila usando `working-directory: PngTuberFlutuante`.
4. Abra Actions > Gerar APK Android > Run workflow.
5. Aguarde a execução terminar. Abra a execução concluída e baixe o artefato `PNG-Flutuante-APK`.
6. Extraia o ZIP baixado e instale `app-debug.apk` no Android.

A compilação usa Java 17, Gradle 8.9 e Android SDK 35. O APK é debug, para teste/instalação manual; não é um pacote assinado para Play Store.
