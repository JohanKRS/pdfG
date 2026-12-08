# pedefe

Leitor e editor de PDF para Android (feito para tablet), simples, moderno e estável.

- Kotlin + Jetpack Compose (Material 3)
- Motor de PDF: [MuPDF](https://mupdf.com) (Artifex), licença AGPL-3.0
- As anotações são gravadas no próprio PDF no formato padrão (Highlight, Underline,
  StrikeOut, Ink, FreeText, Square, Circle, Line), então aparecem em qualquer leitor.

## Instalar no tablet

1. No tablet, abra <https://github.com/JohanKRS/pedefe/releases> e baixe o `pedefe-x.y.z.apk` mais recente.
2. Toque no arquivo baixado. Na primeira vez o Android pede para permitir
   "instalar apps desconhecidos" para o navegador/gerenciador de arquivos: permita.
3. Versões novas instalam por cima da anterior (mesma assinatura), sem perder dados.

## Backup

Configurações → Backup → "Escolher onde salvar o backup". O seletor do Android abre;
escolha uma pasta (no Google Drive, por exemplo) e confirme o nome `pedefe-backup.zip`.
O app reescreve esse arquivo a cada backup; o Drive guarda as versões anteriores.

## Compilar

Cada push gera o APK no GitHub Actions. Quando a versão no topo do `CHANGELOG.md`
ainda não tem release, o workflow publica uma Release com o APK e as notas da versão.

Localmente: `./gradlew assembleRelease` (precisa do Android SDK).

## Licença

AGPL-3.0 (exigida pelo MuPDF). Veja `LICENSE`.
