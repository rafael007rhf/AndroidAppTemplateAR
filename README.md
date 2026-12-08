# Caça Cristais AR

Jogo Android baseado na arquitetura CameraX/SceneView da branch [feature-sceneview](https://github.com/jailtoncoelho/AndroidAppTemplateAR/tree/feature-sceneview) do professor Jailton Coelho (SceneView 2.2.1, CameraX 1.5.3).

## Como jogar

1. Abra a aba **Cristais** e toque em **Exibir**. A primeira escolha inicia uma rodada de 30 segundos.
2. Toque em **Posicionar** para exibir o cristal sobre a câmera. Arraste para girá-lo.
3. Toque em **Coletar** para ganhar pontos. No celular, dê dois passos físicos em uma área livre de obstáculos para liberar o próximo posicionamento. Cada passo representa 50 cm estimados.
4. O cronômetro continua ao trocar de cor. Quando zerar, **Game Over** mostra o placar; **Jogar novamente** reinicia a partida.

| Cristal | Pontos |
| --- | ---: |
| Azul | 10 |
| Verde | 20 |
| Roxo | 30 |

## Celular e emulador

- **Celular físico:** câmera CameraX, modelos SceneView e detecção de passos nativa (TYPE_STEP_DETECTOR; alternativas TYPE_STEP_COUNTER e acelerômetro heurístico). Conceda câmera e atividade física (Android 10+). Dois passos correspondem a aproximadamente 1 metro, não uma medição de distância em linha reta. Não há ancoragem espacial ARCore. A interface identifica o método de movimento. Se os sensores ou a câmera não funcionarem, informa o problema e não oferece o botão virtual. Não é necessário instalar Serviços do Google Play para RA.
- **Emulador:** cena 3D com câmera virtual, quando disponível, ou fundo estático. Pressione **Avançar 25 cm (virtual)** quatro vezes após a coleta. A simulação é identificada explicitamente.
- A troca de cor não elimina a exigência de movimento. Ao reconstruir a tela, uma nova referência conservadora é usada. Os passos são registrados somente com a tela em primeiro plano após a coleta. O contador de passos pode ter atraso e a estimativa por acelerômetro pode errar. Jogue em local livre de obstáculos, olhando o entorno.

## Como executar

Abra no Android Studio com Android SDK 36, sincronize o Gradle, selecione um aparelho Android (API 24+) ou emulador e execute o módulo `app`. Testes: `bash gradlew :app:testDebugUnitTest` ou `gradlew.bat :app:testDebugUnitTest`.

## Modelos e áudio

Os modelos `cristal_azul.glb`, `cristal_verde.glb`, `cristal_roxo.glb`, a trilha `ambiente.wav` e os efeitos `coleta_*.ogg` são originais do projeto sob [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/). O template mantém a licença MIT em `LICENSE`.
