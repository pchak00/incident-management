CREATE TABLE authentication_accounts (
    engineer_id bigint PRIMARY KEY REFERENCES engineers (id),
    password_hash varchar(60) NOT NULL CHECK (length(password_hash) = 60),
    credential_revision bigint NOT NULL DEFAULT 0 CHECK (credential_revision >= 0)
);

CREATE TABLE authentication_state (
    id integer PRIMARY KEY CHECK (id = 1),
    bootstrap_completed boolean NOT NULL
);

INSERT INTO authentication_state (id, bootstrap_completed) VALUES (1, false);
