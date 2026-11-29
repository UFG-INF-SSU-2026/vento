package com.despensa.consumer.config;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/** Stores the states of the device configuration (insert only: no UPDATE, see db/init/003-configuracao.sql). */
@Repository
public class ConfigRepository {

    private static final String INSERT = "INSERT INTO device_config (device_id, config_version, threshold_warning, "
            + "threshold_critical, window_ms, situacao, motivo, registrado_em) VALUES (?,?,?,?,?,?,?,?)";
    private static final String COLUMNS = "device_id, config_version, threshold_warning, threshold_critical, "
            + "window_ms, situacao, motivo, registrado_em";

    private static final RowMapper<DeviceConfig> MAPPER = (rows, index) -> new DeviceConfig(
            rows.getString("device_id"), rows.getInt("config_version"), rows.getInt("threshold_warning"),
            rows.getInt("threshold_critical"), rows.getInt("window_ms"), rows.getString("situacao"),
            rows.getString("motivo"), rows.getTimestamp("registrado_em").toInstant());

    private final JdbcTemplate jdbc;

    public ConfigRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void save(DeviceConfig c) {
        jdbc.update(INSERT, c.deviceId(), c.configVersion(), c.thresholdWarning(), c.thresholdCritical(),
                c.windowMs(), c.status(), c.reason(), Timestamp.from(c.registeredAt()));
    }

    /** Current state of the device: the row of its highest version (a late ack of an old version does not hide it). */
    public Optional<DeviceConfig> latest(String deviceId) {
        List<DeviceConfig> rows = jdbc.query("SELECT " + COLUMNS + " FROM device_config WHERE device_id = ? "
                + "ORDER BY config_version DESC, id DESC LIMIT 1", MAPPER, deviceId);
        return rows.stream().findFirst();
    }

    /** Most recent row of one version, to know whether an acknowledgement is new. */
    public Optional<DeviceConfig> latestOfVersion(String deviceId, int version) {
        List<DeviceConfig> rows = jdbc.query("SELECT " + COLUMNS + " FROM device_config WHERE device_id = ? "
                + "AND config_version = ? ORDER BY id DESC LIMIT 1", MAPPER, deviceId, version);
        return rows.stream().findFirst();
    }

    public List<String> devices() {
        return jdbc.queryForList("SELECT DISTINCT device_id FROM device_config", String.class);
    }

    public int maxVersion(String deviceId) {
        Integer max = jdbc.queryForObject("SELECT COALESCE(MAX(config_version), 0) FROM device_config "
                + "WHERE device_id = ?", Integer.class, deviceId);
        return max == null ? 0 : max;
    }

    public List<DeviceConfig> history(String deviceId, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM device_config WHERE device_id = ? ORDER BY id DESC LIMIT ?",
                MAPPER, deviceId, limit);
    }
}
