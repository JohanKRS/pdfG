# Changelog

## [0.7.3] - 2026-12-08

### Caixa de texto
- Os botões de negrito e itálico saíram da barra de ferramentas: o estilo é escolhido
  na própria janela da caixa de texto, e a próxima caixa já abre com o último estilo usado.
- Acentos e cedilha aparecem no texto final. O acento das maiúsculas (É, Ã, Ô) era
  cortado no topo da caixa; agora o texto desce um pouco e o acento aparece inteiro.
  Também vale quando o teclado ou o texto colado manda a letra e o sinal separados.
- Uma caixa em negrito (ou um número) não deixa mais as outras caixas da página em
  negrito ou itálico: cada caixa guarda a sua própria fonte. Caixas antigas que já
  ficaram assim continuam como estão.
- Caixa de texto dinâmica: ao selecionar uma caixa de texto aparecem duas alças nas
  laterais. Puxar uma delas muda a largura da caixa, o texto se reorganiza nas linhas
  com a letra do mesmo tamanho e a altura acompanha. Os cantos continuam aumentando ou
  diminuindo a letra junto com a caixa, sem deformar.
- As quebras de linha que você digitou são mantidas; as outras são refeitas a cada
  mudança de largura, também no negrito (que é mais largo).
- Letra maior ou menor na hora: com a caixa de texto selecionada, ao lado do Apagar
  aparece um controle – 16 + com o tamanho da letra. Em texto de uma linha só a caixa
  acompanha a letra; em texto que quebra em linhas a largura fica e o texto se
  reorganiza. Cada toque entra no desfazer.

## [0.7.2] - 2026-12-08

### Toque duplo animado
- A troca entre "página na largura" e "página inteira na altura" agora é animada,
  rápida e suave (menos de um terço de segundo), em vez de pular de uma vez.
- Indo para a largura, o ponto tocado fica parado embaixo do dedo durante o zoom.
  Indo para a altura, a página desliza até ficar inteira no meio da tela.
- Começar uma pinça (dois dedos) durante a animação interrompe na hora.

### Marca-texto sem somar a cor
- Passar o marca-texto de novo num trecho já marcado não escurece mais a cor (antes
  amarelo sobre amarelo virava laranja). Só o que ainda não estava marcado é marcado.
- Com a mesma cor, o trecho novo se junta ao antigo numa faixa só por linha.
- Com outra cor, a marcação antiga fica como está e a nova pega só o resto, sem
  sobrepor as pontas.
- Marcar de novo algo que já estava todo marcado não muda nada (nem entra no desfazer).
- Linhas vazias no meio da seleção (entre uma tabela e um parágrafo, por exemplo) não
  ganham mais aquela bolinha solta de marca-texto ou de sublinhado.

## [0.7.1] - 2026-12-08

### Mudar o tamanho sem deformar
- Linhas, setas, quadrados, círculos e traços de caneta não esticam mais ao mudar o
  tamanho ou puxar uma ponta: o item é desenhado de novo como na hora de criar, com a
  mesma espessura de traço e a mesma ponta de seta.
- Caixa de texto: o canto agora aumenta ou diminui a letra junto com a caixa (antes só
  a caixa mudava e o texto voltava ao tamanho antigo ao soltar). A caixa muda de
  tamanho por igual, sem achatar a letra.

### Selecionar vários de uma vez
- Com "Selecionar", arraste o dedo num espaço vazio da página: um retângulo aparece e
  tudo que ele tocar fica selecionado (setas, formas, caneta, textos, números e
  marcações de texto).
- Arraste qualquer ponto dentro do contorno para mover tudo junto, ou toque em Apagar
  para apagar tudo junto. Desfazer volta tudo de uma vez.
- Marcações presas ao texto (marca-texto normal, sublinhado, riscado) entram na
  seleção para apagar, mas ficam no lugar quando o grupo é movido.
- Com "Selecionar", a página rola com dois dedos, como nas outras ferramentas.
  Com "Só a caneta desenha" ligado, o dedo continua rolando e a caneta puxa o retângulo.

### Variações num gesto só
- Segure o botão de uma ferramenta (seta, formas, caneta, números…) e, sem soltar,
  deslize o dedo ou a caneta até a opção: ela acende embaixo do dedo e, ao soltar em
  cima, fica escolhida e o menu fecha.
- Só segurar e soltar no botão continua como antes: o menu fica aberto para escolher
  com um toque.

### Toque duplo para encaixar a página
- Sem nenhuma ferramenta escolhida, toque duas vezes na página: o primeiro toque duplo
  encaixa a página na largura da tela; o seguinte mostra a página tocada inteira na
  altura da tela (só essa página, não o documento todo). Depois alterna entre os dois.
- Na largura, o ponto tocado fica embaixo do dedo. Encaixada na altura, a página
  continua encaixada ao girar o tablet ou abrir o painel de busca.

## [0.7.0] - 2026-12-08

### Arrastar e mudar o tamanho do que você marcou
- Com "Selecionar", toque no item e arraste para mover. Funciona com caneta,
  marca-texto livre, setas, quadrados, círculos, caixas de texto, notas e números.
- Bolinhas nos cantos mudam o tamanho (caneta, seta curva, quadrado, círculo, texto).
- Em linhas e setas retas, as bolinhas ficam nas pontas: puxe uma ponta para mudar
  a direção e o comprimento. A seta grossa e a pontuda refazem a ponta sozinhas.
- O número em sequência anda junto com o círculo.
- Enquanto arrasta, o item aparece no lugar novo e some do lugar antigo.
- Texto em negrito ou itálico continua assim depois de mover ou mudar o tamanho.
- Desfazer volta o item para onde estava.
- Marcações presas ao texto (marca-texto normal, sublinhado, riscado) seguem só
  podendo ser apagadas: elas acompanham as linhas do texto.

### Correção do app fechando sozinho
- Achada e corrigida a causa do "erro nativo" que fechava o app de vez em quando,
  às vezes logo depois de salvar ou com o app em segundo plano. Ao gravar a cor de
  preenchimento, o tracejado, o número em sequência ou as pontas da seta grossa, uma
  função do MuPDF (a biblioteca de PDF) ficava com uma referência a menos e a mesma
  memória acabava liberada duas vezes, estragando a memória do app. O pedefe não usa
  mais essa função.
- Novo teste automático de memória: a mesma versão do MuPDF, com um verificador de
  memória, roda o motor de PDF do app em centenas de edições, desfazer e salvamentos
  a cada versão. Esse teste reproduziu o erro e confirma a correção.

### Correções
- Marca-texto, sublinhado e riscado agora fazem uma faixa contínua em cada linha.
  Em texto justificado (espaços largos entre as palavras) a marca saía "picotada".
- Setas, linhas, formas e marcações não piscam mais ao soltar o dedo: o desenho fica
  na tela até a página com a anotação aparecer.
- O número em sequência fica no centro da bolinha (antes ficava um pouco acima;
  o "1" também ficava torto para a esquerda). Vale para os números novos.

### Tela acesa
- Saiu a opção "Tela sempre ligada". No lugar, em Ajustes, "Tela acesa": Sistema
  (o tempo normal do Android), 10, 15 ou 20 minutos sem tocar na tela.

### Diagnóstico
- Quando o app fecha por um erro nativo (Android 12 ou mais novo), o relatório de erro
  agora traz onde o erro aconteceu (biblioteca e função). Isso ajuda a achar a causa
  dos fechamentos raros logo depois de salvar.
- Nos testes automáticos no emulador, os verificadores de memória do Android
  (malloc debug e GWP-ASan) ficam ligados para o app.

### Seleção precisa
- Para selecionar, é preciso tocar no traço de verdade, e não no retângulo em volta.
  Uma linha curva não "ocupa" mais a área toda ao redor dela, e um quadrado ou
  círculo vazado se seleciona pela borda (dá para tocar no que está dentro dele).
- Com a caneta (stylus) a folga é menor, para escolher com precisão.
- Depois de selecionado, dá para arrastar o item pelo traço ou, em quadrados e
  círculos, pelo meio. Itens pequenos podem ser pegos em qualquer ponto perto deles.

## [0.6.0] - 2026-12-08

### Segure o botão para ver as variações
- Marca-texto, seta, quadrado, círculo, números, caneta e sublinhar têm um triângulo no canto:
  segure o botão para escolher a variação. Um toque simples usa a última escolhida,
  e o ícone mostra qual é. As escolhas ficam guardadas para a próxima vez.
- A espessura saiu do botão separado e foi para dentro dessas variações (fina, média ou
  grossa), e cada ferramenta lembra a sua: dá para ter caneta fina e seta grossa.

### Setas
- Nove tipos, como no OmaSnap e nos editores de captura de tela: seta, seta cheia,
  seta pontuda, seta grossa, seta dupla, seta curva, ponto e seta, linha e linha tracejada.
- A seta curva segue o caminho do dedo ou da caneta, e a ponta fica onde você soltar.

### Marca-texto livre
- Segurando o marca-texto: "No texto" (como antes, gruda nas linhas) ou "Livre", um traço
  largo e translúcido feito à mão, para páginas escaneadas, tabelas e figuras.

### Novo: números em sequência
- Botão "Números": cada toque na página coloca um círculo com o próximo número
  (1, 2, 3…). Ao escolher a ferramenta, a contagem continua do maior número da página.
- Segurando o botão: mudar o próximo número (− e +), recomeçar do 1, tamanho
  (pequeno, médio, grande) e contagem com letras (A, B, C).
- O círculo usa a cor da caneta, e o número fica escuro sobre cores claras.
- Apagar o número apaga o círculo junto. Desfazer volta a contagem.

### Linha reta segurando no fim
- Com a caneta ou o marca-texto livre, pare o dedo (ou a caneta) no fim do traço por meio
  segundo: o traço vira uma linha reta do começo até ali, e dá para ajustar a ponta antes
  de soltar. O aparelho vibra quando endireita.

### Caixa de texto
- Tamanhos P, M, G e GG, que acompanham o tamanho da página (antes era sempre 12 pt,
  pequeno demais no celular e em páginas grandes ou escaneadas). O app lembra o último.
- O botão "Inserir" fica cinza enquanto não há texto e acende ao digitar (no tema escuro
  ele parecia escurecer justamente quando ligava).

### Biblioteca
- Para tirar um PDF da lista: segure o item ou toque no ⋮ do lado direito. O arquivo
  continua no aparelho.

### Quadrado e círculo
- Contorno, preenchido (translúcido, dá para ler o que fica embaixo) ou tracejado.

### Sublinhar
- Reto ou ondulado.

## [0.5.0] - 2026-12-08

### Fonte nova: Figtree
- A fonte do app agora é a Figtree, escolhida pela Gisa: continua grossa, mas com o traço
  uniforme, sem as junções finas ("tornozelos") da Bricolage. O conteúdo dos PDFs não muda.

### Barra de ferramentas sem rolar
- Com o tablet deitado, todas as ferramentas da barra da esquerda aparecem de uma vez,
  até o Desfazer e o Refazer. Os botões se ajustam à altura da tela; numa tela muito baixa,
  a barra vira duas colunas.
- Negrito e itálico ficam lado a lado, e a espessura da caneta e das formas virou um botão só
  (toque nele para escolher). Assim a barra não muda de tamanho ao trocar de ferramenta.
- Com o tablet em pé, a barra de baixo também encolhe um pouco para caber sem rolar.

### Novo: abrir PDFs com o pedefe
- Ajustes → "Abrir PDFs com o pedefe": mostra se o pedefe já é o app padrão para PDFs.
  Se não for, o botão leva até a escolha do Android (escolha o pedefe e depois "Sempre").
  Se outro app estiver como padrão, o cartão explica como tirá-lo e abre os ajustes dele.

### Celular
- O botão de abrir PDF do topo da biblioteca virou só "+" (o texto era cortado) e as abas
  ficaram mais juntas.

## [0.4.0] - 2026-12-08

### Importante: desinstale a versão anterior uma vez
- O APK agora é assinado com uma chave nova, guardada só nos segredos do GitHub
  (a antiga ficava visível no repositório, que é público).
- Por isso, antes de instalar esta versão, desinstale o pedefe do tablet. Os PDFs e as anotações
  salvas neles não são afetados. Recentes, marcadores e ajustes voltam com "Restaurar backup",
  se o backup estava ligado.

### Correção importante: marcações que sumiam ao salvar de novo
- Até a 0.3.0, quando o mesmo PDF era salvo mais de uma vez sem ser fechado (o salvamento
  automático faz isso a cada poucos minutos), cada gravação apagava a anterior no arquivo:
  marcações feitas antes podiam sumir e páginas inseridas podiam desaparecer.
  Agora cada gravação guarda tudo o que foi feito.
- Por causa disso, depois de salvar o "Desfazer" recomeça do zero. Uma marcação já salva
  continua podendo ser apagada: toque nela com "Selecionar" e use "Apagar".
- O backup .zip das versões anteriores podia sair corrompido e não restaurar.
  Depois de atualizar, faça um backup novo em Ajustes → Backup → "Fazer backup agora".

### Novo: layout para tablet em pé
- Com o tablet em pé, as ferramentas ficam numa barra embaixo e a página usa a largura toda.
- A busca e os marcadores abrem numa folha que sobe de baixo, com abas e setas de anterior/próximo.
- Biblioteca e Ajustes se ajeitam à tela em pé e ao celular. Nos Ajustes, o tema e o ícone ficam juntos em "Aparência".

### Mais leve e mais rápido
- O APK de release agora é otimizado pelo R8: tira o código que o app não usa e otimiza o resto.
  O APK fica bem menor e o app carrega muito menos código na memória.
- Os testes automáticos no emulador agora rodam sobre esse mesmo APK otimizado.

### Novo: relatório de erros
- Se o app fechar sozinho, na abertura seguinte ele oferece enviar um relatório (WhatsApp, e-mail…).
  Ele cobre também erros no motor de PDF, falta de memória e travamentos (Android 11 ou mais novo).
- O relatório tem só informações técnicas e os nomes dos PDFs abertos, nada do conteúdo.
- Ajustes → Relatórios de erro: reenviar o último relatório ou enviar um diagnóstico.

### Estabilidade
- Quando o tablet avisa que a memória está acabando, o app libera as imagens das páginas
  e o cache do PDF, em vez de arriscar ser fechado.
- Uma falha nos testes automáticos agora sempre impede a publicação da release.

## [0.3.0] - 2026-12-08

### Novo visual (layout D3 aprovado)
- Todas as telas no layout D3, com letra grossa e legível (fonte Bricolage Grotesque).
- Dois temas: **Escuro** (Contraste, laranja) e **Claro** (Selva, claro com detalhes em verde).
  Escolha em Ajustes → Tema; o padrão acompanha o tema do tablet.
- Biblioteca: cartão "Continuar lendo" com miniatura da página e progresso, lista de recentes com
  número de páginas e porcentagem lida, e aba de Marcadores com os marcadores de todos os PDFs.
- Leitor: barra do topo compacta para a página ganhar espaço; ferramentas numa barra vertical à
  esquerda, com as 4 cores fixas em grade logo abaixo do marca-texto e os botões N e I do texto;
  painel à direita com a busca e os marcadores.
- Ajustes em cartões: salvar sozinho, tela sempre ligada, tema, desenhar só com a caneta, backup,
  cores fixas, atalhos (com as teclas desenhadas) e ícone do app.

### Novo
- Toque no número da página (no topo do leitor) para ir direto a qualquer página.
- A busca mostra o trecho do texto onde a palavra aparece em cada resultado.

### Estabilidade
- Ao fechar um PDF, o app termina de salvar e de gerar a miniatura antes de liberar a memória,
  e qualquer tarefa atrasada é recusada com segurança em vez de derrubar o app.

## [0.2.0] - 2026-12-08

### Novo: backup automático
- O backup é um arquivo .zip com os PDFs (e as anotações), bookmarks, recentes, cores e atalhos.
- Você escolhe onde ele fica pelo seletor do próprio Android, por exemplo numa pasta do Google Drive,
  e o app lembra e grava sempre ali. Não precisa configurar nada no Google.
- Automático a cada 1, 3, 6, 12 ou 24 horas, só quando algo mudou. O Google Drive guarda as versões anteriores do arquivo.
- Botão "Fazer backup agora" e status do último backup nas configurações.
- Restaurar: escolha o arquivo de backup, marque os PDFs e a pasta do tablet; os bookmarks voltam junto.

### Novo: ícone "Pilha"
- Ícone novo do app (pe/de/fe empilhado).
- Dá para escolher a cor do ícone em Configurações → Ícone do app.

### Testes
- Novos testes automáticos: salvar no arquivo original e reabrir, e gerar o backup e ler o PDF de dentro dele.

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
