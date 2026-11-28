#pragma once
#include <stdint.h>

// Regras da configuração remota (docs/contract.md).
// Funções puras, sem dependência do ESP32, para permitir teste no computador (K5).
// Os nomes dos campos são os definidos no plano do Marco 4.

struct ConfiguracaoDispositivo {
  uint32_t configVersion;
  int32_t  thresholdWarning;
  int32_t  thresholdCritical;
  uint32_t windowMs;
};

const int32_t MARGEM_HISTERESE      = 20;
const int32_t MINIMO_LIMIAR_CRITICO = 20;
const int32_t MAXIMO_LIMIAR_ATENCAO = 460;
const int32_t MINIMO_JANELA_MS      = 10000;
const int32_t MAXIMO_JANELA_MS      = 120000;

enum DecisaoConfig {
  APLICAR,
  REENVIAR_CONFIRMACAO,
  REJEITAR_VERSAO_ANTIGA,
  REJEITAR_FORA_DA_FAIXA
};

inline bool faixaValida(int32_t thresholdWarning, int32_t thresholdCritical, int32_t windowMs) {
  return thresholdCritical >= MINIMO_LIMIAR_CRITICO
      && thresholdWarning <= MAXIMO_LIMIAR_ATENCAO
      && thresholdWarning - MARGEM_HISTERESE >= thresholdCritical
      && windowMs >= MINIMO_JANELA_MS
      && windowMs <= MAXIMO_JANELA_MS;
}

// a versão é avaliada antes da faixa
inline DecisaoConfig avaliarConfig(uint32_t versaoSalva, uint32_t versaoRecebida,
                                   int32_t thresholdWarning, int32_t thresholdCritical,
                                   int32_t windowMs) {
  if (versaoRecebida < versaoSalva)  return REJEITAR_VERSAO_ANTIGA;
  if (versaoRecebida == versaoSalva) return REENVIAR_CONFIRMACAO;
  if (!faixaValida(thresholdWarning, thresholdCritical, windowMs)) return REJEITAR_FORA_DA_FAIXA;
  return APLICAR;
}