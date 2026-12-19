-- Creating the index fails if existing rows collide. Leave those identities for operator review.
CREATE UNIQUE INDEX engineers_email_identity_uidx ON engineers (lower(btrim(email) COLLATE "und-x-icu"));
ALTER TABLE engineers DROP CONSTRAINT engineers_email_key;
