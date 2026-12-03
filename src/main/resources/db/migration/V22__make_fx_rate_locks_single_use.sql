ALTER TABLE fx_info
    ADD CONSTRAINT uk_fx_info_lock_id UNIQUE (lock_id);
