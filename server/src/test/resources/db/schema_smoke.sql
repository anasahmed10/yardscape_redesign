-- Runs only against the disposable PostGIS CI database after Flyway migration.
\set ON_ERROR_STOP on
BEGIN;

INSERT INTO users (id, role) VALUES
    ('00000000-0000-4000-8000-000000000001', 'HOST'),
    ('00000000-0000-4000-8000-000000000002', 'SHOPPER');
INSERT INTO user_profiles (user_id, display_name)
VALUES ('00000000-0000-4000-8000-000000000001', 'Example host');
INSERT INTO yard_sale_events (id, host_user_id, title, starts_at, ends_at, status)
VALUES ('00000000-0000-4000-8000-000000000010', '00000000-0000-4000-8000-000000000001',
        'Example event', '2030-01-01 10:00+00', '2030-01-01 12:00+00', 'PUBLISHED');
INSERT INTO event_public_locations (event_id, neighborhood, city, area_description, approximate_geography)
VALUES ('00000000-0000-4000-8000-000000000010', 'Example neighborhood', 'Example city', 'Near the park',
        ST_SetSRID(ST_MakePoint(-73.9, 40.7), 4326)::geography);
INSERT INTO event_private_locations (event_id, street_address, city, region, postal_code, precise_geography, access_instructions)
VALUES ('00000000-0000-4000-8000-000000000010', 'Example private address', 'Example city', 'XX', '00000',
        ST_SetSRID(ST_MakePoint(-73.91, 40.71), 4326)::geography, 'Example private instructions');
INSERT INTO rsvps (id, event_id, shopper_user_id, status, location_visibility)
VALUES ('00000000-0000-4000-8000-000000000020', '00000000-0000-4000-8000-000000000010',
        '00000000-0000-4000-8000-000000000002', 'ACCEPTED', 'RSVP_ACCEPTED');

DO $$
BEGIN
    IF (SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success) <> 1 THEN
        RAISE EXCEPTION 'initial migration was not applied exactly once';
    END IF;
    IF (SELECT count(*) FROM public_event_previews) <> 1 THEN
        RAISE EXCEPTION 'published event missing from public projection';
    END IF;
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = current_schema() AND table_name = 'public_event_previews'
          AND column_name IN ('street_address', 'unit', 'postal_code', 'precise_geography',
                              'access_instructions', 'email', 'phone', 'shopper_user_id', 'location_visibility')
    ) THEN
        RAISE EXCEPTION 'sensitive field present in public projection';
    END IF;
    IF pg_get_viewdef('public_event_previews'::regclass) ~* '(event_private_locations|rsvps)' THEN
        RAISE EXCEPTION 'public projection references a protected table';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM public_event_previews
        WHERE ST_DWithin(approximate_geography,
                         ST_SetSRID(ST_MakePoint(-73.9, 40.7), 4326)::geography, 100)
    ) THEN
        RAISE EXCEPTION 'public PostGIS geography query failed';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_indexes WHERE schemaname = current_schema()
                   AND indexname = 'event_public_locations_geography_idx' AND indexdef LIKE '% USING gist %') THEN
        RAISE EXCEPTION 'public geography GiST index missing';
    END IF;
END $$;

DO $$
BEGIN
    BEGIN
        INSERT INTO rsvps (id, event_id, shopper_user_id)
        VALUES ('00000000-0000-4000-8000-000000000021', '00000000-0000-4000-8000-000000000010',
                '00000000-0000-4000-8000-000000000002');
        RAISE EXCEPTION 'duplicate RSVP accepted';
    EXCEPTION WHEN unique_violation THEN NULL;
    END;
    BEGIN
        UPDATE yard_sale_events SET status = 'INVALID' WHERE id = '00000000-0000-4000-8000-000000000010';
        RAISE EXCEPTION 'invalid event status accepted';
    EXCEPTION WHEN check_violation THEN NULL;
    END;
    BEGIN
        UPDATE rsvps SET status = 'CANCELLED' WHERE id = '00000000-0000-4000-8000-000000000020';
        RAISE EXCEPTION 'cancelled RSVP retained accepted reveal';
    EXCEPTION WHEN check_violation THEN NULL;
    END;
    BEGIN
        UPDATE yard_sale_events SET host_user_id = '00000000-0000-4000-8000-000000000099'
        WHERE id = '00000000-0000-4000-8000-000000000010';
        RAISE EXCEPTION 'event accepted nonexistent host';
    EXCEPTION WHEN foreign_key_violation THEN NULL;
    END;
    BEGIN
        INSERT INTO event_photos (id, event_id, storage_key, public_visible)
        VALUES ('00000000-0000-4000-8000-000000000030', '00000000-0000-4000-8000-000000000010',
                'example', true);
        RAISE EXCEPTION 'unapproved photo made public';
    EXCEPTION WHEN check_violation THEN NULL;
    END;
END $$;

UPDATE yard_sale_events SET status = 'HIDDEN' WHERE id = '00000000-0000-4000-8000-000000000010';
DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM public_event_previews) THEN
        RAISE EXCEPTION 'hidden event present in public projection';
    END IF;
END $$;
ROLLBACK;
