# Manual de Configuração do Ambiente

Guia genérico para configurar o VS Code com PlatformIO e Wokwi para simulação de projetos ESP32.

---

## Requisitos

- [VS Code](https://code.visualstudio.com/)
- Conexão com internet
- Conta gratuita em [wokwi.com](https://wokwi.com) para ativação da licença

---

## 1. Instalar o VS Code

Baixar e instalar a versão estável em [code.visualstudio.com](https://code.visualstudio.com/).

---

## 2. Instalar a extensão PlatformIO

1. Abrir o VS Code
2. Acessar a aba de extensões (`Ctrl+Shift+X`)
3. Buscar por `PlatformIO IDE`
4. Instalar a extensão publicada por **PlatformIO**
5. Aguardar a instalação completa (pode levar alguns minutos na primeira vez)
6. Reiniciar o VS Code quando solicitado

Referência: [docs.platformio.org](https://docs.platformio.org/en/latest/integration/ide/vscode.html)

---

## 3. Instalar a extensão Wokwi for VS Code

1. Na aba de extensões, buscar por `Wokwi`
2. Instalar a extensão publicada por **Wokwi**
3. Após a instalação, pressionar `F1` e executar o comando `Wokwi: Request a New License`
4. O navegador abrirá e solicitará login em [wokwi.com](https://wokwi.com)
5. Após o login, o navegador pode pedir permissão para abrir o VS Code. Autorize para concluir a ativação da licença

A licença fica associada ao VS Code do computador, não ao projeto. Quem já ativou antes não precisa repetir.

Referência: [docs.wokwi.com/vscode/getting-started](https://docs.wokwi.com/vscode/getting-started)

---

## 4. Abrir e compilar um projeto PlatformIO

1. No VS Code, acessar `Arquivo > Abrir Pasta` e selecionar a pasta do projeto PlatformIO (aquela onde está o `platformio.ini`)
2. O PlatformIO detecta o projeto automaticamente e instala as dependências declaradas em `platformio.ini`
3. Para compilar, clicar no ícone de visto (✓) na barra inferior do VS Code ou pressionar `Ctrl+Alt+B`

Também é possível compilar pelo terminal: pressionar `F1`, executar `PlatformIO: New Terminal` e rodar `pio run`.

---

## 5. Configurar e iniciar a simulação Wokwi

O Wokwi precisa de dois arquivos na pasta do projeto, ao lado do `platformio.ini`:

- **`diagram.json`:** descreve o circuito (componentes e conexões).
- **`wokwi.toml`:** indica ao Wokwi qual firmware compilado usar.

O PlatformIO não gera o `wokwi.toml`. Ele é criado manualmente e aponta para os arquivos gerados na compilação. Exemplo para um projeto com ambiente `esp32dev`:

```toml
[wokwi]
version = 1
firmware = '.pio/build/esp32dev/firmware.bin'
elf = '.pio/build/esp32dev/firmware.elf'
```

O nome `esp32dev` deve ser o mesmo do ambiente declarado no `platformio.ini`.

Para iniciar:

1. Compilar o projeto (seção 4)
2. Pressionar `F1` e executar `Wokwi: Start Simulator`
3. O simulador abre em um painel lateral com o circuito definido em `diagram.json`
4. O monitor serial exibe a saída do firmware em tempo real

Referência: [docs.wokwi.com/vscode/project-config](https://docs.wokwi.com/vscode/project-config)

---

## 6. Simulação com rede (WiFi e MQTT)

Projetos que usam WiFi funcionam no Wokwi com a rede virtual `Wokwi-GUEST` (sem senha), que dá acesso à internet.

O simulador roda isolado e, por padrão, não alcança serviços na sua máquina (como um broker MQTT em `localhost`). Para isso existe o Private Gateway do Wokwi, ativado no `wokwi.toml`. Consulte a documentação para a sintaxe atual e para saber se o seu plano da conta inclui esse recurso.

Referência: [docs.wokwi.com/guides/esp32-wifi](https://docs.wokwi.com/guides/esp32-wifi)

---

## Solução de Problemas Comuns

**Monitor serial em branco:** verificar se o `platformio.ini` contém `monitor_speed = 115200` e se o firmware chama `Serial.begin(115200)` no `setup()`.

**Wokwi não encontra o firmware:** compilar o projeto pelo PlatformIO antes de iniciar o simulador e conferir se os caminhos no `wokwi.toml` existem.

**`pio` não é reconhecido no terminal:** o comando nem sempre está no PATH. Pressionar `F1` e executar `PlatformIO: New Terminal`, onde o `pio` já funciona.

**Falha ao solicitar a licença:** verificar a conexão com a internet e repetir `Wokwi: Request a New License`. A licença gratuita é pessoal e, se expirar, o mesmo comando a renova.