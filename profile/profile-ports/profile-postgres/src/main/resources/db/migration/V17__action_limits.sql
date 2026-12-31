CREATE TABLE action_limits
(
    id               SERIAL PRIMARY KEY,
    user_id          VARCHAR(128) NOT NULL,
    action           VARCHAR(36)  NOT NULL,
    period           VARCHAR(25)  NOT NULL,
    value            DECIMAL      NOT NULL,
    value_currency   VARCHAR(32)  NOT NULL,
    enabled          BOOLEAN      NOT NULL,
    valid_from       TIMESTAMP,
    valid_until      TIMESTAMP,
    description      VARCHAR(255),
    created_by       VARCHAR(80)  NOT NULL,
    updated_by       VARCHAR(80)  NOT NULL,
    create_date      TIMESTAMP    NOT NULL,
    last_update_date TIMESTAMP    NOT NULL
);

-- A disabled rule can be re-enabled or edited without changing its identity.
CREATE UNIQUE INDEX action_limit_scope ON action_limits (user_id, action, period);

CREATE TABLE action_limit_history
(
    revision SERIAL PRIMARY KEY,
    LIKE action_limits
);
CREATE INDEX action_limit_history_user ON action_limit_history (user_id, revision);

CREATE FUNCTION audit_action_limit() RETURNS TRIGGER
    LANGUAGE plpgsql AS
$$
BEGIN
    INSERT INTO action_limit_history (id, user_id, action, period,
                                      value, value_currency, enabled, valid_from, valid_until, description, created_by,
                                      updated_by, create_date, last_update_date)
    VALUES (NEW.id, NEW.user_id, NEW.action, NEW.period,
            NEW.value, NEW.value_currency, NEW.enabled, NEW.valid_from, NEW.valid_until, NEW.description,
            NEW.created_by, NEW.updated_by, NEW.create_date, NEW.last_update_date);
    RETURN NEW;
END;
$$;

CREATE TRIGGER action_limit_revision
    AFTER INSERT OR UPDATE
    ON action_limits
    FOR EACH ROW
EXECUTE FUNCTION audit_action_limit();

CREATE TABLE action_limit_default
(
    id         SERIAL PRIMARY KEY,
    user_level VARCHAR(50)  NOT NULL,
    action     VARCHAR(36)  NOT NULL,
    period     VARCHAR(25)  NOT NULL CHECK (period IN ('DAY', 'WEEK', 'MONTH')),
    name       VARCHAR(100) NOT NULL,
    value      DECIMAL      NOT NULL CHECK (value >= 0),
    UNIQUE (user_level, action, period)
);
