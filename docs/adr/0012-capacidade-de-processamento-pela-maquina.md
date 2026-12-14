# ADR 0012 - A capacidade de processamento sai da máquina

## Status

Aceita.

## Contexto

O fingerprint de fotos de uma biblioteca grande roda por horas, e os limites de paralelismo foram
medidos num notebook i7-11390H (4 núcleos, 8 threads): 4 workers no pool e 3 processos ffmpeg de
foto, escolhidos para que o computador continuasse utilizável durante a passada. Os números ficaram
fixos no `application.properties`, e numa máquina de 24 núcleos o Nimbus continuava trabalhando como
naquele notebook.

Subir os limites à mão (16 workers, 12 processos) mostrou que eles não eram o único freio. Medido numa
biblioteca real, com o Nimbus instalado:

| Configuração | Fotos/s | CPU da máquina | ffmpeg vivos (média / máx.) |
| --- | --- | --- | --- |
| 4 workers, limite 3 | ~30 | - | - |
| 16 workers, limite 12 | ~26 | 47% | 5,1 / 8, e zero em 13% das amostras |

Mais limite não trouxe mais vazão, e a amostragem dos processos explicava por quê. Havia três custos
somados:

1. **Decodificação inteira de uma foto para usar 1024 pixels.** O JPEG era decodificado no tamanho
   original e reduzido a 32×32 depois; isso era quase todo o custo de uma foto.
2. **O lote era a barreira.** O engine buscava 200 fotos, as dividia em grupos de 25 (no máximo
   8 processos, qualquer que fosse o limite) e só gravava quando o lote inteiro terminava. No fim de
   cada lote, todos os workers menos um esperavam o grupo mais lento, e o lote seguinte só era
   buscado depois da gravação.
3. **Limites fixos**, que não acompanham a máquina.

## Decisão

### Decodificação reduzida, com identificador novo

O comando de foto passa `-lowres 2` antes de cada entrada: o decodificador de JPEG entrega a imagem
em 1/4 do tamanho, e o resto do pipeline (lanczos para 32×32, cinza, DCT) não muda. Formatos cujo
decodificador não reduz (PNG, WebP, GIF, BMP, TIFF, HEVC) ignoram a opção e saem idênticos ao
anterior.

Medido em 400 JPEGs da biblioteca, com o comando de grupo do produto:

| Decodificação | Fotos/s (3 processos) | Fotos/s (24 processos) | Distância do hash ao anterior (mediana / p99 / máx.) |
| --- | --- | --- | --- |
| inteira | 39,6 | 105 | - |
| 1/2 | - | 104 | 2 / 16 / 38 |
| **1/4** | **72,5** | **216** | **4 / 20 / 50** |
| 1/8 | - | 142 | 4 / 24 / 94 |

1/4 fica com quase todo o ganho de 1/8 e com metade da cauda. Os casos de maior distância são prints
de tela e documentos quase brancos: com pouco contraste, quase todos os coeficientes ficam colados à
mediana, e qualquer diferença na amostra vira muitos bits. Pequeno, mas não nulo; por isso é
`FFMPEG_LANCZOS_PHASH_256_V2`, e não o V1 mais rápido - a mesma regra que fez do vídeo por seek o
`FRAMES_V2`. As linhas V1 ficam como estão (a V60 é só aditiva), V1 e V2 nunca se comparam, e as fotos
voltam a pendentes até o backlog refazê-las.

`-threads 1` por processo também foi medido e não fez diferença (74,6 contra 72,5 fotos/s com
3 processos; 216 contra 220 com 24), então ficou de fora.

### Cada grupo grava quando termina

O grupo de 25 fotos é gravado pela thread que o calculou, assim que termina, na mesma transação com
`pin()` de antes. As gravações passam por uma porta só (`DrainTally`), uma de cada vez: uma gravação
custa milissegundos diante dos segundos de ffmpeg que a produziram, e em paralelo só ganhariam
transações esperando os locks umas das outras ao esquecer relações entre arquivos de grupos
diferentes. A recusa do `pin()` interrompe todas as gravações seguintes, como antes.

O tamanho da busca passa a sair do pool: quatro rodadas de grupos para cada worker, com o lote fixo
de 200 como piso. Como cada grupo já está gravado ao terminar, uma busca maior não aumenta o que um
kill pode jogar fora; ao contrário, o que se perde agora são só os grupos em andamento, e não mais a
busca inteira.

Um grupo cujo produtor lança exceção, em vez de responder item a item pelos `Outcome`, não respondeu
por nenhuma foto e fica pendente. O produtor de fotos só faz isso quando a thread foi interrompida (o
run sendo desligado), e antes esse caso gastava uma tentativa de cada foto do grupo.

### Limites a partir do número de processadores

Sem variável de ambiente, `ProcessingCapacity` deriva os valores de
`Runtime.availableProcessors()`:

| Valor | Fórmula | 8 processadores | 24 processadores |
| --- | --- | --- | --- |
| workers | máx(4, p/2) | 4 | 12 |
| ffmpeg de foto | máx(1, p/2 − 1) | 3 | 11 |
| ffmpeg de vídeo | máx(4, p/4) | 4 | 6 |

As fórmulas foram escolhidas para devolver, na máquina de 8 processadores onde os limites foram
medidos, exatamente os valores medidos lá - quem tem uma máquina parecida não vê diferença - e para
crescer a partir dali, deixando cerca de metade da máquina para quem a está usando. As variáveis
`NIMBUS_FILE_MANAGER_PROCESSING_WORKERS`, `NIMBUS_FILE_MANAGER_FFMPEG_PHOTO_HASH_LIMIT` e
`NIMBUS_FILE_MANAGER_FFMPEG_VIDEO_FRAME_LIMIT` continuam valendo por cima do cálculo.

O cálculo é por contagem de processadores, e não por medição em tempo de execução. Medir exigiria
uma passada de calibração com fotos do próprio usuário, competindo com ele pela máquina justamente
quando ela começa a trabalhar, para escolher entre números que a contagem já acerta na ordem de
grandeza. Se uma máquina pedir outro valor, a variável de ambiente resolve.

## Alternativa rejeitada: NVDEC

Decodificar os quadros de vídeo na GPU (`-hwaccel cuda`, e também `d3d11va`) foi medido numa
RTX 5070, em 24 vídeos HEVC da biblioteca (5 quadros cada):

| Decodificação | Vídeos/s (4 processos) | Vídeos/s (12 processos) |
| --- | --- | --- |
| CPU | 2,51 | 2,88 |
| CUDA | 1,81 | 1,71 |
| D3D11VA | 1,46 | - |

A GPU fica mais lenta. Cada quadro é um ffmpeg curto que decodifica um quadro só, e abrir o contexto
do decodificador de hardware custa mais do que decodificar esse quadro na CPU. Os pixels saíram
idênticos; a diferença é só de tempo. Não foi implementado.

## Consequências

- Depois da atualização, todas as fotos voltam a pendentes uma vez, para o V2.
- Na máquina de 24 núcleos, o app instalado fazia ~26 fotos/s; o comando de grupo com decodificação
  reduzida, medido isolado, faz ~216. O que separa os dois números era a barreira do lote e os
  limites fixos, que são o que esta decisão remove.
- Numa máquina como a do notebook de 8 threads, os limites ficam iguais, e o ganho vem da
  decodificação reduzida (1,8× com 3 processos) e do fim da barreira do lote.
- O vídeo continua no caminho item a item, com o lote fixo: amostrar quadros por seek espera o disco
  mais do que a CPU, e triplicar os processos rendeu ~15%.