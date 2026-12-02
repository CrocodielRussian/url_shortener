DO $$
BEGIN
    IF to_regclass('public.users') IS NOT NULL THEN
        ALTER TABLE users
            ADD COLUMN IF NOT EXISTS keycloak_subject VARCHAR(255);

        ALTER TABLE users
            ALTER COLUMN username DROP NOT NULL,
            ALTER COLUMN password DROP NOT NULL;

        CREATE UNIQUE INDEX IF NOT EXISTS ux_users_keycloak_subject
            ON users(keycloak_subject);
    END IF;
END
$$;