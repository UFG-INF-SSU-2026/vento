# Relatório da parte do Kelvin (atualizado em 08/12/2026)

Escopo: firmware do ESP32, broker, segurança da comunicação, implantação com Docker e documentação, seguindo o `docs/contract.md`. A fila de reenvio no firmware foi feita em 07/12, em resposta ao feedback do Marco 4. Como executar: [README.md](README.md) e [docs/implantacao.md](docs/implantacao.md).

## O que está pronto

| Item | Situação | Onde |
|---|---|---|
| Base do Marco 4 criada a partir do Marco 3 | Pronto | `marco-4/` |
| Contrato das mensagens alinhado ao plano: tópicos de configuração e confirmação, campos, faixas e regras de versão | Pronto | `docs/contract.md` |
| ACL ampliada com os tópicos de configuração: o ESP32 lê só a própria configuração e publica a confirmação; o backend publica configurações e lê as confirmações | Pronto | `acl.txt`, `mosquitto.conf` |
| Teste negativo do broker: conexão sem certificado, certificado de outra autoridade, três operações proibidas pela ACL e um controle positivo | Pronto, 6 de 6 | `teste-negativo.cmd`, `teste-negativo.sh` |
| **Configuração remota no firmware**: o ESP32 assina o tópico a cada conexão, decifra, recusa versão antiga e valores fora da faixa, aplica os limites e a janela de envio, salva na NVS e responde com confirmação cifrada | Pronto | `producer/src/main.cpp`, `producer/src/validacao_config.h` |
| Recuperação da configuração após reinício pela mensagem retida no broker | Pronto | `producer/src/main.cpp` |
| Ferramenta de teste que gera uma configuração cifrada para publicar direto no broker, sem passar pelo backend | Pronto | `testes/PublicarConfig.java` |
| **Fila de reenvio no firmware**: com o broker fora do ar, o ESP32 continua lendo, guarda até 30 eventos com o identificador e os horários originais e os envia em ordem ao reconectar | Pronto | `producer/src/fila_eventos.h`, `producer/src/main.cpp` |
| Banco, broker e backend com Docker Compose, com um serviço que gera os certificados e a configuração do backend automaticamente | Pronto | `docker-compose.yml`, `docker/preparar.sh`, `consumer-java/Dockerfile`, `generate-certs.sh` |
| Diagramas de componentes e de sequência atualizados, com os três produtores, a configuração remota e a fila de reenvio | Pronto | `docs/architecture-components.puml`, `docs/architecture-sequence.puml` |
| Documentação de implantação: versões, certificados, ordem de execução, credenciais de teste e alternativa manual | Pronto | `docs/implantacao.md`, `README.md` |

## Verificado nesta rodada

Pilha no Docker (banco, broker com a ACL nova e backend do Hugo) e firmware no Wokwi. As capturas estão em `docs/evidencias-testes/firmware_producer/`.

### Teste negativo do broker

Execução do `teste-negativo.cmd` contra o broker em `localhost:8883`. As duas primeiras linhas mostram a rejeição de identidade inválida: o broker recusou a conexão sem certificado e a conexão com certificado emitido por outra autoridade. As três seguintes mostram a rejeição de operação sem permissão pela ACL: o backend não conseguiu publicar telemetria, e o ESP32 não conseguiu publicar configuração nem receber telemetria. A última é o controle positivo, em que o backend publica uma configuração e o ESP32 a recebe. Resultado: 6 de 6.

![Teste negativo do broker](docs/evidencias-testes/firmware_producer/teste-negativo_producer.png)

### Falha de comunicação: início

Serial do ESP32 no Wokwi no momento em que o broker foi parado. O erro `SSL - The connection indicated an EOF` mostra que o ESP32 detectou o encerramento da conexão, e as linhas `[READ]` logo em seguida mostram que as leituras das três células não foram interrompidas pela queda.

![Início da falha de comunicação](docs/evidencias-testes/firmware_producer/falha_serial_esp32_1.png)

### Falha de comunicação: recuperação

Serial do ESP32 no fim da queda. O erro `Connection reset by peer` corresponde a uma tentativa de reconexão recusada enquanto o broker ainda estava indisponível, e as leituras seguem normalmente. Quando o broker volta, `MQTT reconnected` e `Config subscribed` mostram que o ESP32 restabeleceu a conexão sozinho e voltou a assinar o tópico de configuração, sem reinício do dispositivo.

![Recuperação da falha de comunicação](docs/evidencias-testes/firmware_producer/falha_serial_esp32_2.png)

### Histórico preservado após reinício

Contagem dos eventos de telemetria gravados no banco antes e depois de reiniciar banco, broker e backend com `docker compose stop` e `docker compose start`. Antes do reinício havia 51 eventos e, 90 segundos depois, 55. A contagem não diminuiu, o que mostra que o histórico foi preservado, e o aumento mostra que o ESP32 reconectou e o sistema voltou a gravar novos eventos.

![Histórico preservado após reinício](docs/evidencias-testes/firmware_producer/historico_reinicio_producer.png)

### Configuração remota

- Com a ferramenta `testes/PublicarConfig.java` e o `mosquitto_pub`, uma configuração publicada direto no broker é aplicada pelo ESP32, que responde `"status":"APLICADA"` no serial.
- Uma versão menor que a salva é recusada com `VERSAO_ANTIGA`, e valores fora da faixa são recusados com `FORA_DA_FAIXA`, mantendo a configuração atual.
- No fluxo completo com o aplicativo do Hugo, o firmware no Wokwi confirmou a versão 5 enviada pela aba Ajustes, e o aplicativo passou de "aguardando" para "aplicada".

## Atendimento ao feedback do Marco 4

| Apontamento | Alteração | Evidência |
|---|---|---|
| O firmware reiniciava a janela mesmo quando a publicação falhava, e o evento era perdido | Cada evento entra em uma fila já montado, com `eventId`, `windowStart` e `windowEnd` definitivos, e só sai depois que o broker aceita a publicação. A reconexão é tentada a cada 2 s sem interromper as leituras, e os eventos pendentes são enviados em ordem, do mais antigo para o mais novo | `producer/src/fila_eventos.h` e as capturas de falha e recuperação acima |
| Mostrar a rejeição de identidade inválida e de operação sem permissão, a preservação do histórico após reinício e a recuperação de uma falha de comunicação | Execução do teste negativo do broker, da queda e retorno do broker com o ESP32 em execução e do reinício da pilha com contagem dos eventos no banco | As quatro capturas acima |

## Limitações

1. A fila de reenvio fica na RAM e se perde se o ESP32 reiniciar. Ela guarda 30 eventos, cerca de 5 minutos de queda com três células, e depois descarta os mais antigos, registrando o aviso no serial.
2. A gravação da configuração na NVS está implementada, mas não pôde ser comprovada, porque o Wokwi não preserva essa memória entre execuções. A mensagem retida no broker cobre esse caso.
3. O firmware não tem testes automatizados próprios e foi verificado por execução no Wokwi. A validação da configuração e a fila foram escritas como funções puras, sem dependência do ESP32, para permitir testes no computador em uma evolução futura.
4. Se o banco for apagado, a versão da configuração volta a 1 e o ESP32 recusa as novas versões até a simulação ser reiniciada.
5. A chave privada do ESP32 e a chave do conteúdo ficam no `certs.h`, dentro do firmware, e podem ser extraídas por quem tiver acesso físico ao dispositivo.
6. O banco temporal (TimescaleDB), opcional no plano, não foi implementado, e os comandos de implantação para Linux e macOS não foram testados.