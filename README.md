# Caça Cristais AR

Jogo Android de realidade aumentada baseado no template do professor Jailton Coelho.

## Como jogar

1. Abra a aba **Cristais** e toque em **Exibir** para escolher um dos três modelos. A primeira escolha inicia uma rodada de 30 segundos.
2. Aponte a câmera para uma superfície iluminada e toque em **Posicionar** quando o botão estiver disponível. Arraste na câmera para girar o cristal.
3. Toque em **Coletar** para ganhar pontos. Cada cristal toca um som de coleta próprio. Antes de posicionar outro cristal, afaste-se horizontalmente pelo menos 1 metro do local onde estava ao posicionar o anterior. O botão permanece bloqueado e mostra a distância restante. Trocar a cor não elimina essa regra.
4. Quando o cronômetro zerar, a tela **Game Over** mostra a pontuação final. **Jogar novamente** zera o placar e deixa a nova rodada aguardando a escolha de um cristal.

| Cristal | Pontos por coleta |
| --- | ---: |
| Azul | 10 |
| Verde | 20 |
| Roxo | 30 |

O deslocamento é estimado pela posição da câmera do ARCore no plano horizontal (X/Z), não pelo GPS. Girar o celular sem mudar de posição não conta. Se a sessão AR for recriada ou retomada, o primeiro rastreamento válido estabelece uma nova referência conservadora de 1 metro, sem liberar o bloqueio. Jogue em uma área livre de obstáculos e observe o entorno.

O cronômetro e o placar são compartilhados entre as abas. O cronômetro continua correndo ao trocar de cor. A trilha ambiente acompanha a tela da câmera.

## Como executar

1. Abra o projeto no Android Studio e sincronize o Gradle com o Android SDK 36.
2. Conecte um celular Android compatível com ARCore, com a depuração USB ativa e os Serviços do Google Play para RA atualizados.
3. Execute o módulo `app` e conceda a permissão de câmera.

Os testes de pontuação e cronômetro podem ser executados com `bash gradlew :app:testDebugUnitTest` no Linux ou macOS, ou `gradlew.bat :app:testDebugUnitTest` no Windows.

## Modelos e áudio

Os modelos `cristal_azul.glb`, `cristal_verde.glb` e `cristal_roxo.glb`, a trilha `ambiente.wav` e os efeitos `coleta_*.ogg` são originais do projeto e estão sob [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/). O template mantém sua licença MIT, disponível em `LICENSE`.
