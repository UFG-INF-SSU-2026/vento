#!/usr/bin/env bash
# Teste negativo de segurança do broker (Marco 4, tarefa K3)
# Uso, dentro de marco-4 e com o broker no ar:  bash teste-negativo.sh
# No Windows:  .\teste-negativo.cmd

set -u

# impede o Git Bash no Windows de converter "/CN=..." em caminho de arquivo
export MSYS_NO_PATHCONV=1

# a partir daqui só caminhos relativos, que funcionam nos três sistemas
cd "$(dirname "${BASH_SOURCE[0]}")" || exit 1

SERVIDOR="localhost"
PORTA="8883"
SEGUNDOS_ESPERA=5
PASTA_TEMPORARIA="teste-temp"
# os arquivos falsos ficam em teste-temp/certs, que o .gitignore já ignora
PASTA_FALSA="$PASTA_TEMPORARIA/certs"

ESP32="certs/esp32"
BACKEND="certs/consumer"
TOPICO_TELEMETRIA="despensa/teste/telemetria"
TOPICO_CONFIG="despensa/teste/config"

total=0
aprovados=0

encerrar_com_erro() {
  echo "[ERRO] $1" >&2
  exit 1
}

localizar_programa() {
  local nome="$1"
  if command -v "$nome" >/dev/null 2>&1; then
    command -v "$nome"
  elif [ -x "/c/Program Files/mosquitto/$nome.exe" ]; then
    echo "/c/Program Files/mosquitto/$nome.exe"
  else
    return 1
  fi
}

MOSQUITTO_PUB="$(localizar_programa mosquitto_pub)" || encerrar_com_erro "mosquitto_pub não encontrado"
MOSQUITTO_SUB="$(localizar_programa mosquitto_sub)" || encerrar_com_erro "mosquitto_sub não encontrado"
command -v openssl >/dev/null 2>&1 || encerrar_com_erro "openssl não encontrado"

for arquivo in ca.crt esp32.crt esp32.key consumer.crt consumer.key; do
  [ -f "certs/$arquivo" ] || encerrar_com_erro "certs/$arquivo não encontrado. Gere os certificados"
done

trap 'rm -rf "$PASTA_TEMPORARIA"' EXIT
mkdir -p "$PASTA_FALSA"

# publicar <certificado ou vazio> <tópico> <mensagem>
publicar() {
  local certificado="$1" topico="$2" mensagem="$3"
  if [ -n "$certificado" ]; then
    "$MOSQUITTO_PUB" -h "$SERVIDOR" -p "$PORTA" --cafile certs/ca.crt \
      --cert "$certificado.crt" --key "$certificado.key" \
      -t "$topico" -q 1 -m "$mensagem" >"$PASTA_TEMPORARIA/publicacao.log" 2>&1
  else
    "$MOSQUITTO_PUB" -h "$SERVIDOR" -p "$PORTA" --cafile certs/ca.crt \
      -t "$topico" -q 1 -m "$mensagem" >"$PASTA_TEMPORARIA/publicacao.log" 2>&1
  fi
}

# testar_entrega <certificado que publica> <certificado que assina> <tópico>
# retorna 0 se a mensagem chegou e 1 se não chegou
testar_entrega() {
  local publicador="$1" assinante="$2" topico="$3"
  local marcador="teste-$$-$RANDOM$RANDOM"
  local saida="$PASTA_TEMPORARIA/recebido.log"
  local erros="$PASTA_TEMPORARIA/assinante.log"
  local processo codigo

  "$MOSQUITTO_SUB" -h "$SERVIDOR" -p "$PORTA" --cafile certs/ca.crt \
    --cert "$assinante.crt" --key "$assinante.key" \
    -t "$topico" -q 1 -C 1 -W "$SEGUNDOS_ESPERA" >"$saida" 2>"$erros" &
  processo=$!
  sleep 2

  if ! kill -0 "$processo" 2>/dev/null && ! grep -qi "denied" "$erros"; then
    encerrar_com_erro "O assinante encerrou antes do teste: $(cat "$erros")"
  fi

  if ! publicar "$publicador" "$topico" "$marcador" &&
     ! grep -qiE "denied|not authori" "$PASTA_TEMPORARIA/publicacao.log"; then
    encerrar_com_erro "A publicação falhou por outro motivo: $(cat "$PASTA_TEMPORARIA/publicacao.log")"
  fi

  wait "$processo"
  codigo=$?
  # códigos esperados: 0 (recebeu) e 27 (tempo esgotado sem receber)
  if [ "$codigo" -ne 0 ] && [ "$codigo" -ne 27 ] && ! grep -qi "denied" "$erros"; then
    encerrar_com_erro "O assinante falhou com código $codigo: $(cat "$erros")"
  fi

  grep -q "$marcador" "$saida"
}

# registrar <0 para passou> <descrição>
registrar() {
  total=$((total + 1))
  if [ "$1" -eq 0 ]; then
    aprovados=$((aprovados + 1))
    echo "[PASSOU] $2"
  else
    echo "[FALHOU] $2"
  fi
}

# sem essa verificação, um broker desligado pareceria uma recusa de conexão
publicar "$ESP32" "$TOPICO_TELEMETRIA" "verificacao" ||
  encerrar_com_erro "Não foi possível conectar com um certificado válido. O broker está no ar? $(cat "$PASTA_TEMPORARIA/publicacao.log")"

# CA e certificado de cliente falsos, com o mesmo nome do ESP32
{
  openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj "/CN=CAFalsa" \
    -keyout "$PASTA_FALSA/ca-falsa.key" -out "$PASTA_FALSA/ca-falsa.crt" &&
  openssl req -newkey rsa:2048 -nodes -subj "/CN=esp32-kelvin-01" \
    -keyout "$PASTA_FALSA/intruso.key" -out "$PASTA_FALSA/intruso.csr" &&
  openssl x509 -req -in "$PASTA_FALSA/intruso.csr" -days 1 \
    -CA "$PASTA_FALSA/ca-falsa.crt" -CAkey "$PASTA_FALSA/ca-falsa.key" \
    -CAcreateserial -out "$PASTA_FALSA/intruso.crt"
} >"$PASTA_TEMPORARIA/openssl.log" 2>&1 ||
  encerrar_com_erro "Erro no OpenSSL: $(cat "$PASTA_TEMPORARIA/openssl.log")"

echo
echo "Teste negativo do broker $SERVIDOR:$PORTA"
echo

if publicar "" "$TOPICO_TELEMETRIA" "intruso"; then resultado=1; else resultado=0; fi
registrar "$resultado" "Conexão sem certificado foi recusada"

if publicar "$PASTA_FALSA/intruso" "$TOPICO_TELEMETRIA" "intruso"; then resultado=1; else resultado=0; fi
registrar "$resultado" "Conexão com certificado de outra CA foi recusada"

if testar_entrega "$BACKEND" "$BACKEND" "$TOPICO_TELEMETRIA"; then resultado=1; else resultado=0; fi
registrar "$resultado" "Backend não publica em telemetria"

if testar_entrega "$ESP32" "$ESP32" "$TOPICO_CONFIG"; then resultado=1; else resultado=0; fi
registrar "$resultado" "ESP32 não publica em config"

if testar_entrega "$ESP32" "$ESP32" "$TOPICO_TELEMETRIA"; then resultado=1; else resultado=0; fi
registrar "$resultado" "ESP32 não recebe telemetria"

if testar_entrega "$BACKEND" "$ESP32" "$TOPICO_CONFIG"; then resultado=0; else resultado=1; fi
registrar "$resultado" "Controle positivo: backend publica em config e ESP32 recebe"

echo
echo "Resultado: $aprovados de $total"
[ "$aprovados" -eq "$total" ]