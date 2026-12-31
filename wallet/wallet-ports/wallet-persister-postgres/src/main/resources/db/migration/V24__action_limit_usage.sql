CREATE TABLE action_limit_usage
(
    id              SERIAL PRIMARY KEY,
    actor_uuid      VARCHAR(80)  NOT NULL,
    action          VARCHAR(36)  NOT NULL,
    operation_id    VARCHAR(128) NOT NULL,
    currency        VARCHAR(25)  NOT NULL,
    amount          DECIMAL      NOT NULL,
    quote_currency  VARCHAR(25)  NOT NULL,
    conversion_rate DECIMAL,
    created_at      TIMESTAMP    NOT NULL,
    UNIQUE (operation_id, action, actor_uuid)
);

CREATE INDEX action_usage_period ON action_limit_usage (actor_uuid, action, created_at);

CREATE TABLE action_limit_total (
                                    id               SERIAL PRIMARY KEY,
                                    actor_uuid       VARCHAR(80)  NOT NULL,
                                    action           VARCHAR(36)  NOT NULL,
                                    period           VARCHAR(25)  NOT NULL,
                                    period_start     TIMESTAMP    NOT NULL,
                                    quote_currency   VARCHAR(25)  NOT NULL,
                                    used             DECIMAL     NOT NULL DEFAULT 0,
                                    unpriced_count   INTEGER     NOT NULL DEFAULT 0,
                                    opened_at        TIMESTAMP   NOT NULL,
                                    reset_at         TIMESTAMP,
                                    reset_by         VARCHAR(80)
);

CREATE UNIQUE INDEX action_limit_total_current ON action_limit_total
    (actor_uuid, action, period, period_start, quote_currency)
    WHERE reset_at IS NULL;

ALTER TABLE action_limit_usage
    ADD COLUMN total_ids INTEGER[] NOT NULL DEFAULT '{}',
    ADD COLUMN released_at TIMESTAMP;

CREATE INDEX action_limit_usage_created_at ON action_limit_usage (created_at);

CREATE FUNCTION add_action_limit_totals(usage_id BIGINT, day_start TIMESTAMP, week_start TIMESTAMP, month_start TIMESTAMP)
    RETURNS INTEGER
    LANGUAGE plpgsql AS $$
DECLARE
    entry action_limit_usage;
    totals INTEGER[];
BEGIN
    SELECT * INTO STRICT entry FROM action_limit_usage WHERE id = usage_id FOR UPDATE;
    IF cardinality(entry.total_ids) > 0 OR entry.released_at IS NOT NULL THEN
        RETURN 0;
    END IF;
    WITH updated AS (
        INSERT INTO action_limit_total (
                                        actor_uuid, action, period, period_start,
                                        quote_currency, used, unpriced_count, opened_at
            )
            SELECT entry.actor_uuid, entry.action, periods.period,
                   periods.period_start,
                   entry.quote_currency,
                   coalesce(entry.amount * entry.conversion_rate, 0),
                   CASE WHEN entry.conversion_rate IS NULL THEN 1 ELSE 0 END,
                   entry.created_at
            FROM (VALUES ('DAY', day_start), ('WEEK', week_start), ('MONTH', month_start)) AS periods(period, period_start)
            WHERE true
            ON CONFLICT (actor_uuid, action, period, period_start, quote_currency)
                WHERE reset_at IS NULL
                DO UPDATE SET used = action_limit_total.used + EXCLUDED.used,
                    unpriced_count = action_limit_total.unpriced_count + EXCLUDED.unpriced_count,
                    opened_at = least(action_limit_total.opened_at, EXCLUDED.opened_at)
            RETURNING id
    )
    SELECT array_agg(id) INTO totals FROM updated;
    UPDATE action_limit_usage SET total_ids = totals WHERE id = usage_id;
    RETURN cardinality(totals);
END;
$$;
