-- TKT-0001: accounts created by an administrator (onboarding) or given a reset password
-- must choose their own password before they can do anything else.
ALTER TABLE app_user ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT FALSE;
