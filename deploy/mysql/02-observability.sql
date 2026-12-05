-- ToolGate observability schema. event_id is nullable for migrated historical rows.
CREATE DATABASE IF NOT EXISTS toolgate_observability DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE toolgate_observability;
CREATE TABLE IF NOT EXISTS tb_call_log (
 id BIGINT NOT NULL AUTO_INCREMENT,
 event_id VARCHAR(64) DEFAULT NULL,
 trace_id VARCHAR(64) NOT NULL,
 app_id BIGINT DEFAULT NULL,
 api_id BIGINT DEFAULT NULL,
 method VARCHAR(8) DEFAULT NULL,
 path VARCHAR(512) DEFAULT NULL,
 status_code INT DEFAULT NULL,
 latency_ms BIGINT DEFAULT NULL,
 client_ip VARCHAR(64) DEFAULT NULL,
 error_code INT DEFAULT NULL,
 request_size INT DEFAULT NULL,
 response_size INT DEFAULT NULL,
 create_time DATETIME NOT NULL,
 PRIMARY KEY (id),
 UNIQUE KEY uk_event_id (event_id),
 KEY idx_trace_id (trace_id),
 KEY idx_app_time (app_id, create_time),
 KEY idx_api_time (api_id, create_time),
 KEY idx_create_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='ToolGate call logs';
CREATE TABLE IF NOT EXISTS tb_usage_stat (
 id BIGINT NOT NULL AUTO_INCREMENT,
 app_id BIGINT NOT NULL,
 api_id BIGINT NOT NULL,
 stat_date DATE NOT NULL,
 call_count BIGINT NOT NULL DEFAULT 0,
 error_count BIGINT NOT NULL DEFAULT 0,
 create_time DATETIME NOT NULL,
 update_time DATETIME NOT NULL,
 PRIMARY KEY (id),
 UNIQUE KEY uk_app_api_date (app_id, api_id, stat_date),
 KEY idx_date (stat_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='ToolGate daily usage stats';