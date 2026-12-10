-- Flyway V2: 允许事务发件箱（outbox_event）超过最大重试次数后转入 DEAD 死信终态，避免毒丸事件阻塞轮询。
ALTER TABLE outbox_event
    DROP CONSTRAINT IF EXISTS ck_outbox_event_status;

ALTER TABLE outbox_event
    ADD CONSTRAINT ck_outbox_event_status
        CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED', 'DEAD'));
