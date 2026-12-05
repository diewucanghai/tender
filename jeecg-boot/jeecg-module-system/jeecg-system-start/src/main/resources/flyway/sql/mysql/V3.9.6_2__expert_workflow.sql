CREATE TABLE tender_expert_record (
  kind VARCHAR(20) NOT NULL,
  id VARCHAR(64) NOT NULL,
  owner_id VARCHAR(100) NOT NULL,
  revision BIGINT NOT NULL,
  payload LONGTEXT NOT NULL,
  PRIMARY KEY(kind,id),
  INDEX ix_expert_owner(kind,owner_id)
);
CREATE TABLE tender_expert_event (
  id VARCHAR(36) PRIMARY KEY,
  task_id VARCHAR(64) NOT NULL,
  request_key VARCHAR(100) NOT NULL,
  event_type VARCHAR(40) NOT NULL,
  actor VARCHAR(100) NOT NULL,
  detail VARCHAR(1000) NOT NULL,
  created_at TIMESTAMP(3) DEFAULT CURRENT_TIMESTAMP(3) NOT NULL,
  UNIQUE(task_id,request_key)
);
CREATE TABLE tender_expert_version (kind VARCHAR(20) NOT NULL, record_id VARCHAR(64) NOT NULL, revision BIGINT NOT NULL, payload LONGTEXT NOT NULL, PRIMARY KEY(kind,record_id,revision));
CREATE TABLE tender_expert_unique_key (kind VARCHAR(20) NOT NULL, value_hash CHAR(64) NOT NULL, record_id VARCHAR(64) NOT NULL, PRIMARY KEY(kind,value_hash), UNIQUE(kind,record_id));
