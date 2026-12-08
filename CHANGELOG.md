# Changelog

## [0.2.0] - 2026-12-08

### Novo: backup no Google Drive
- Backup automático a cada 1, 3, 6, 12 ou 24 horas na pasta "pedefe Backups" do seu Drive.
- Envia só os PDFs que mudaram desde o último backup; o Drive guarda as versões anteriores de cada arquivo.
- Também guarda bookmarks, recentes, cores e atalhos.
- Restaurar: escolha os PDFs e a pasta do tablet; os bookmarks voltam junto.
- Botão "Fazer backup agora" e status do último backup nas configurações.
- Precisa de uma configuração única no Google Cloud (passo a passo em docs/backup-google-drive.md).

### Testes
- Novo teste automático do fluxo completo de salvamento (abrir, anotar, salvar no arquivo original, reabrir).

## [0.1.1] - 2026-12-08

### Mudanças
- O app agora se chama **pedefe** (nome na tela inicial do tablet e nas releases).
- A Release só é publicada depois que os testes automáticos passam num emulador Android:
  todas as anotações, desfazer/refazer, página em branco, busca, salvar e reabrir,
  e um PDF de 600 páginas.
- APK menor (só para tablets ARM, que são praticamente todos).
- O app apaga sozinho as cópias locais de PDFs que saíram da lista de recentes, liberando espaço.
- Proteção extra no salvamento: se a cópia local sumir, o app grava a versão completa em vez de só as mudanças.

## [0.1.0] - 2026-12-08

Primeira versão para teste.

### Leitura
- Abrir PDFs pelo app ou direto do gerenciador de arquivos; lista de recentes que lembra a última página.
- Rolagem contínua, zoom com dois dedos (que também rola a página com qualquer ferramenta ativa).
- Teclado físico: setas, Page Up/Down, espaço, Home/End rolam o documento; ←/→ trocam de página.
- Procurar texto no documento, com navegação entre os resultados.
- Bookmarks por página, com nome opcional.
- Tela sempre ligada enquanto um PDF está aberto (pode desligar nas configurações).

### Edição (anotações padrão do PDF, visíveis em qualquer leitor)
- Destaque (highlight) com cores fixas configuráveis.
- Sublinhar e tachar texto.
- Caneta para desenho livre, com 3 espessuras; opção "desenhar só com a caneta" (o dedo rola).
- Caixa de texto com negrito, itálico, tamanho e cor.
- Formas: seta, quadrado e círculo.
- Selecionar uma anotação e apagar; desfazer e refazer.
- Inserir página em branco.

### Segurança dos dados
- Salvamento automático a cada 3 minutos (configurável) e ao sair do app.
- Salvamento incremental, rápido mesmo em PDFs grandes; o original só é sobrescrito com a versão completa.
- Atalhos de teclado configuráveis (ex.: H liga/desliga o destaque).
