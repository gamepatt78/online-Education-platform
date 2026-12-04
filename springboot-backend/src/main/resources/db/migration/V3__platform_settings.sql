CREATE TABLE platform_settings (
    id smallint PRIMARY KEY CHECK (id = 1),
    payload jsonb NOT NULL CHECK (jsonb_typeof(payload) = 'object')
);
