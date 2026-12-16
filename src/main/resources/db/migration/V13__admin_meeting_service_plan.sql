ALTER TABLE admin_ai_provider_setting
    DROP CONSTRAINT admin_ai_provider_setting_provider_check;

ALTER TABLE admin_ai_provider_setting
    ADD CONSTRAINT admin_ai_provider_setting_provider_check
        CHECK (provider IN ('asr', 'minutes', 'service-plan'));

CREATE OR REPLACE FUNCTION prevent_service_plan_change_during_running_meeting()
RETURNS TRIGGER AS $$
DECLARE
    target_provider VARCHAR(16);
BEGIN
    IF TG_OP = 'DELETE' THEN
        target_provider := OLD.provider;
    ELSE
        target_provider := NEW.provider;
    END IF;
    IF target_provider <> 'service-plan' THEN
        IF TG_OP = 'DELETE' THEN
            RETURN OLD;
        END IF;
        RETURN NEW;
    END IF;

    LOCK TABLE meeting IN SHARE MODE;
    IF EXISTS (
        SELECT 1 FROM meeting
        WHERE status = 'RUNNING'
    ) THEN
        RAISE EXCEPTION 'Cannot change meeting service plan while a video meeting is running'
            USING ERRCODE = '23514';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER guard_service_plan_update_during_running_meeting
BEFORE INSERT OR UPDATE OR DELETE ON admin_ai_provider_setting
FOR EACH ROW
EXECUTE FUNCTION prevent_service_plan_change_during_running_meeting();
