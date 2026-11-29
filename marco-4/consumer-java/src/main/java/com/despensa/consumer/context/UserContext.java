package com.despensa.consumer.context;

/** Where the user is, as far as the last valid location sample says. */
public enum UserContext {
    EM_CASA,
    NO_MERCADO,
    EM_TRANSITO,
    /** No valid sample: none was received yet, or the last one is older than its validity. */
    DESCONHECIDO
}
