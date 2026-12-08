# Caça Cristais AR

Jogo Android de realidade aumentada baseado no template do professor Jailton Coelho, com a arquitetura de fallback da branch [feature-sceneview](https://github.com/jailtoncoelho/AndroidAppTemplateAR/tree/feature-sceneview) (commit `ed416147360d2cf6a823c8fc512513747280e88c`, SceneView 2.2.1 e CameraX 1.5.3).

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
2. Selecione um emulador Android (API 24 ou superior, imagem API 35/36 recomendada, gráficos por hardware/automáticos) ou conecte um celular compatível com ARCore.
3. Execute o módulo `app`. A câmera é opcional no modo de simulação.

### Emulador (simulação) e celular (RA real)

Como na branch do professor, o emulador inicia sem ARCore. A cena 3D usa SceneView com a câmera do CameraX ao fundo quando disponível; se a câmera falhar, o aplicativo muda para a visualização 3D estática. Ambos os modos são identificados como **SIMULAÇÃO**, sem ancoragem no mundo real. Após posicionar/coletar um cristal, pressione **Avançar 25 cm (virtual)** quatro vezes para cumprir 1 metro virtual e liberar o próximo posicionamento. O placar, o cronômetro, a rotação e os efeitos sonoros funcionam com as mesmas regras da partida. No celular físico, o aplicativo solicita a instalação ou atualização dos Serviços do Google Play para RA, quando necessário, antes de iniciar ARCore. A distância é medida pelo rastreamento real; os controles virtuais são exclusivos de emuladores. Perda temporária de rastreamento mantém o modo AR, sem trocar automaticamente para simulação. Se o aparelho não for compatível ou a sessão falhar, o aplicativo informa o problema e permite tentar novamente. A reconstrução da tela mantém a exigência de deslocamento, com uma nova referência.

Os testes de pontuação e cronômetro podem ser executados com `bash gradlew :app:testDebugUnitTest` no Linux ou macOS, ou `gradlew.bat :app:testDebugUnitTest` no Windows.

## Modelos e áudio

Os modelos `cristal_azul.glb`, `cristal_verde.glb` e `cristal_roxo.glb`, a trilha `ambiente.wav` e os efeitos `coleta_*.ogg` são originais do projeto e estão sob [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/). O template mantém sua licença MIT, disponível em `LICENSE`.
