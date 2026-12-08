# Configurar o backup no Google Drive

O pedefe usa a autorização oficial do Google. Não existe senha nem chave dentro do
app: o Google reconhece o app pelo **nome do pacote** e pela **impressão digital
SHA-1** da assinatura. Por isso é preciso cadastrar o app uma única vez no Google
Cloud, com a sua conta Google. É gratuito e leva uns 10 minutos.

Dados do app (copie daqui):

| Campo | Valor |
|---|---|
| Nome do pacote | `com.johankrs.pdfg` |
| SHA-1 | `4E:8D:44:73:1D:A2:34:FD:E3:DE:70:C4:D9:4B:92:89:EE:39:D8:5F` |
| Escopo | `https://www.googleapis.com/auth/drive.file` |

## Passo a passo (no computador)

1. Abra <https://console.cloud.google.com/> com a conta Google que vai receber os backups.
2. No topo, em **Selecionar projeto**, clique em **Novo projeto**. Nome: `pedefe`. Crie e selecione o projeto.
3. Menu ☰ → **APIs e serviços** → **Biblioteca**. Procure **Google Drive API** e clique em **Ativar**.
4. Menu ☰ → **APIs e serviços** → **Tela de consentimento OAuth** (abre o *Google Auth Platform*). Clique em **Começar** e preencha:
   - Nome do app: `pedefe`; e-mail de suporte: o seu;
   - Público: **Externo**;
   - Dados de contato: o seu e-mail. Aceite os termos e crie.
5. Em **Público** (Audience), clique em **Publicar app** e confirme (**Em produção**).
   O app só pede o escopo `drive.file` (acesso apenas aos arquivos que ele mesmo cria),
   que o Google classifica como não sensível, então não precisa de verificação.
   Se deixar em "Teste", a autorização expira a cada 7 dias e o backup automático para.
6. Em **Clientes**, clique em **Criar cliente**:
   - Tipo de aplicativo: **Android**;
   - Nome do pacote: `com.johankrs.pdfg`;
   - Impressão digital SHA-1: `4E:8D:44:73:1D:A2:34:FD:E3:DE:70:C4:D9:4B:92:89:EE:39:D8:5F`;
   - Clique em **Criar**. Não precisa copiar nada: o app não usa o ID do cliente.
7. (Opcional) Em **Acesso a dados**, **Adicionar ou remover escopos**, marque
   `.../auth/drive.file` e salve.

As mudanças no Google costumam valer em alguns minutos (às vezes até 1 hora).

## No tablet

1. A conta Google que vai receber os backups precisa estar no tablet
   (Configurações do Android → Contas). Pode ser a sua ou a da sua esposa.
2. No pedefe: **Configurações → Backup no Google Drive → Conectar Google Drive**,
   escolha a conta e toque em **Permitir**.
3. Escolha de quanto em quanto tempo (1, 3, 6, 12 ou 24 horas). Use **Fazer backup agora** para testar.

Os arquivos ficam na pasta **pedefe Backups** do Drive:
- um arquivo por PDF (com as anotações), atualizado no lugar. O próprio Drive guarda as versões
  anteriores: no Drive, clique com o botão direito no arquivo → **Gerenciar versões**;
- `pedefe-dados.json`: bookmarks, lista de recentes, cores e atalhos.

Só PDFs que mudaram desde o último backup são enviados de novo.

## Restaurar

**Configurações → Backup no Google Drive → Restaurar…** → marque os PDFs → escolha a pasta
do tablet onde eles serão salvos. Os bookmarks de cada PDF voltam junto, e você pode
restaurar também cores e atalhos.

## Se der erro

- **"O Google recusou o app (código 10)"**: o cliente Android do passo 6 está com o nome do
  pacote ou o SHA-1 diferente da tabela acima, ou ainda não propagou (espere alguns minutos).
- **"Conta Google desconectada"**: toque em *Desconectar conta* e conecte de novo.
