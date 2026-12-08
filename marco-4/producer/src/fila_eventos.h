#pragma once
#include <stddef.h>
#include <stdint.h>
#include <string.h>

// Fila de reenvio dos eventos de telemetria (docs/contract.md).
// O evento entra já montado (JSON com eventId, windowStart e windowEnd originais) e só sai
// da fila depois que o broker aceitou a publicação. Funções puras, sem dependência do ESP32,
// para permitir teste no computador.

#define FILA_CAPACIDADE     30
#define FILA_TAMANHO_TOPICO 48
#define FILA_TAMANHO_JSON   520

struct EntradaFila {
  char topico[FILA_TAMANHO_TOPICO];
  char json[FILA_TAMANHO_JSON];
};

struct FilaEventos {
  EntradaFila itens[FILA_CAPACIDADE];
  size_t      inicio;
  size_t      tamanho;
  uint32_t    descartados;   // eventos perdidos por fila cheia
};

enum ResultadoEmpilhar {
  EMPILHADO,
  EMPILHADO_DESCARTANDO_MAIS_ANTIGO,
  RECUSADO_TAMANHO
};

inline ResultadoEmpilhar empilhar(FilaEventos& fila, const char* topico, const char* json) {
  if (strlen(topico) >= FILA_TAMANHO_TOPICO || strlen(json) >= FILA_TAMANHO_JSON) {
    fila.descartados++;
    return RECUSADO_TAMANHO;
  }
  ResultadoEmpilhar resultado = EMPILHADO;
  if (fila.tamanho == FILA_CAPACIDADE) {
    fila.inicio = (fila.inicio + 1) % FILA_CAPACIDADE;
    fila.tamanho--;
    fila.descartados++;
    resultado = EMPILHADO_DESCARTANDO_MAIS_ANTIGO;
  }
  EntradaFila& destino = fila.itens[(fila.inicio + fila.tamanho) % FILA_CAPACIDADE];
  strcpy(destino.topico, topico);
  strcpy(destino.json, json);
  fila.tamanho++;
  return resultado;
}

// primeiro evento da fila, ou nullptr se estiver vazia (não remove)
inline const EntradaFila* frenteDaFila(const FilaEventos& fila) {
  return fila.tamanho == 0 ? nullptr : &fila.itens[fila.inicio];
}

// remover só depois que a publicação foi aceita pelo broker
inline void removerDaFila(FilaEventos& fila) {
  if (fila.tamanho == 0) return;
  fila.inicio = (fila.inicio + 1) % FILA_CAPACIDADE;
  fila.tamanho--;
}
