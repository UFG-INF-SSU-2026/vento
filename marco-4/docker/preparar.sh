#!/usr/bin/env bash
# Executado dentro do container, antes do broker e do backend.
# Gera os certificados (se não existirem) e a configuração do backend para o Docker.
set -euo pipefail
cd "${PASTA_PROJETO:-/projeto}"

CONFIGURACAO="docker/config/consumer.properties"
JAR="${ARQUIVO_JAR:-/app/consumer.jar}"

# o Docker cria a pasta certs vazia ao montá-la, então a verificação é pelo arquivo
if [ ! -f certs/ca.crt ]; then
  echo "[PREPARAR] Gerando certificados"
  bash generate-certs.sh
  echo "[PREPARAR] Certificados novos: recompile o firmware (pio run)"
fi

if ! openssl x509 -in certs/broker.crt -noout -text | grep -q "DNS:mosquitto"; then
  echo "[ERRO] Os certificados atuais não servem para o Docker." >&2
  echo "[ERRO] Apague a pasta certs, suba de novo e recompile o firmware." >&2
  exit 1
fi

for arquivo in certs/consumer.p12 certs/api.p12 certs/payload.key producer/src/certs.h; do
  [ -f "$arquivo" ] || { echo "[ERRO] $arquivo não existe. Apague a pasta certs e suba de novo." >&2; exit 1; }
done

echo "[PREPARAR] Criando a configuração do backend"
# gera o hash bcrypt de uma senha lida da entrada padrão (a ferramenta imprime "...: {bcrypt}$2a...")
gerar_hash() {
  printf '%s\n' "$1" |
    java -cp "$JAR" -Dloader.main=com.despensa.consumer.security.HashPasswordTool \
         org.springframework.boot.loader.launch.PropertiesLauncher |
    grep -o '{bcrypt}.*'
}
hash_admin="$(gerar_hash "$SENHA_API")"
hash_app="$(gerar_hash "$SENHA_APP")"

mkdir -p docker/config
{
  tr -d '\r' < consumer-java/consumer.example.properties |
    grep -v -e '^db\.url=' -e '^db\.user=' -e '^db\.password=' \
            -e '^api\.app\.password\.hash=' -e '^api\.admin\.password\.hash='
  printf '\n'
  printf 'db.url=jdbc:postgresql://postgres:5432/%s\n' "$POSTGRES_DB"
  printf 'db.user=%s\n' "$APP_DB_USER"
  printf 'db.password=%s\n' "$APP_DB_PASSWORD"
  printf 'api.admin.password.hash=%s\n' "$hash_admin"
  printf 'api.app.password.hash=%s\n' "$hash_app"
} > "$CONFIGURACAO"
echo "[PREPARAR] Concluído"
