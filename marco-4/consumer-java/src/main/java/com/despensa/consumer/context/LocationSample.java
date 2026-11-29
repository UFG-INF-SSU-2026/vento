package com.despensa.consumer.context;

import java.time.Instant;

/** One location reading sent by the phone. The constructor rejects values outside the contract. */
public record LocationSample(double lat, double lon, double accuracyMeters, Instant sampledAt) {

    public LocationSample {
        if (!Double.isFinite(lat) || lat < -90 || lat > 90) throw new IllegalArgumentException("lat out of range");
        if (!Double.isFinite(lon) || lon < -180 || lon > 180) throw new IllegalArgumentException("lon out of range");
        if (!Double.isFinite(accuracyMeters) || accuracyMeters < 0) {
            throw new IllegalArgumentException("accuracyMeters must be >= 0");
        }
        if (sampledAt == null) throw new IllegalArgumentException("sampledAt is required");
    }
}
