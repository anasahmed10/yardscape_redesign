-- PostGIS must be installed and enabled by the database administrator before migration.
-- UUIDs are supplied by the application. No development or production data is seeded.
CREATE TABLE users (
    id uuid PRIMARY KEY,
    email text,
    phone text,
    role text NOT NULL DEFAULT 'SHOPPER' CHECK (role IN ('SHOPPER', 'HOST', 'REVIEWER', 'ADMIN')),
    verification_state text NOT NULL DEFAULT 'UNVERIFIED' CHECK (verification_state IN ('UNVERIFIED', 'VERIFIED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    disabled_at timestamptz,
    deleted_at timestamptz
);

CREATE TABLE user_profiles (
    user_id uuid PRIMARY KEY REFERENCES users(id),
    display_name text NOT NULL,
    trust_signals text[] NOT NULL DEFAULT '{}',
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- Store only one-way token/challenge hashes. Never persist bearer tokens or codes.
CREATE TABLE sessions (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id),
    refresh_token_hash text NOT NULL UNIQUE,
    platform text,
    device_label text,
    created_at timestamptz NOT NULL DEFAULT now(),
    last_used_at timestamptz,
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz
);
CREATE INDEX sessions_user_id_idx ON sessions(user_id);

CREATE TABLE auth_challenges (
    id uuid PRIMARY KEY,
    user_id uuid REFERENCES users(id),
    delivery_target text NOT NULL,
    code_hash text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL,
    consumed_at timestamptz
);
CREATE INDEX auth_challenges_user_id_idx ON auth_challenges(user_id);

CREATE TABLE yard_sale_events (
    id uuid PRIMARY KEY,
    host_user_id uuid NOT NULL REFERENCES users(id),
    title text NOT NULL,
    description text NOT NULL DEFAULT '',
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL,
    status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PUBLISHED', 'CANCELLED', 'COMPLETED', 'HIDDEN')),
    published_at timestamptz,
    cancelled_at timestamptz,
    hidden_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (ends_at > starts_at)
);
CREATE INDEX yard_sale_events_host_user_id_idx ON yard_sale_events(host_user_id);
CREATE INDEX yard_sale_events_status_window_idx ON yard_sale_events(status, starts_at, ends_at);

CREATE TABLE event_public_locations (
    event_id uuid PRIMARY KEY REFERENCES yard_sale_events(id) ON DELETE CASCADE,
    neighborhood text NOT NULL,
    city text NOT NULL,
    region text,
    area_description text NOT NULL,
    distance_label text,
    approximate_geography geography(Point, 4326)
);
CREATE INDEX event_public_locations_geography_idx ON event_public_locations USING gist (approximate_geography);

-- Sensitive: exact addresses, unit/gate details, coordinates and access instructions.
-- This table is never a public discovery source; production access controls are required.
CREATE TABLE event_private_locations (
    event_id uuid PRIMARY KEY REFERENCES yard_sale_events(id) ON DELETE CASCADE,
    street_address text NOT NULL,
    unit text,
    city text NOT NULL,
    region text NOT NULL,
    postal_code text NOT NULL,
    precise_geography geography(Point, 4326),
    access_instructions text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE event_categories (
    event_id uuid NOT NULL REFERENCES yard_sale_events(id) ON DELETE CASCADE,
    category_key text NOT NULL,
    PRIMARY KEY (event_id, category_key)
);
CREATE TABLE event_payment_types (
    event_id uuid NOT NULL REFERENCES yard_sale_events(id) ON DELETE CASCADE,
    payment_type text NOT NULL,
    PRIMARY KEY (event_id, payment_type)
);
CREATE TABLE event_accessibility_notes (
    event_id uuid NOT NULL REFERENCES yard_sale_events(id) ON DELETE CASCADE,
    note text NOT NULL,
    PRIMARY KEY (event_id, note)
);
CREATE TABLE event_photos (
    id uuid PRIMARY KEY,
    event_id uuid NOT NULL REFERENCES yard_sale_events(id) ON DELETE CASCADE,
    storage_key text NOT NULL,
    description text,
    position integer NOT NULL DEFAULT 0 CHECK (position >= 0),
    moderation_status text NOT NULL DEFAULT 'PENDING' CHECK (moderation_status IN ('PENDING', 'APPROVED', 'REJECTED', 'REMOVED')),
    public_visible boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (NOT public_visible OR moderation_status = 'APPROVED')
);
CREATE INDEX event_photos_event_id_idx ON event_photos(event_id);

-- Sensitive: location_visibility and attendee identity are never public event fields.
CREATE TABLE rsvps (
    id uuid PRIMARY KEY,
    event_id uuid NOT NULL REFERENCES yard_sale_events(id),
    shopper_user_id uuid NOT NULL REFERENCES users(id),
    status text NOT NULL DEFAULT 'REQUESTED' CHECK (status IN ('REQUESTED', 'ACCEPTED', 'FULL', 'WAITLISTED', 'CANCELLED', 'DECLINED', 'REMOVED')),
    location_visibility text NOT NULL DEFAULT 'RSVP_REQUESTED' CHECK (location_visibility IN ('PUBLIC_APPROXIMATION', 'RSVP_REQUESTED', 'RSVP_ACCEPTED', 'REVOKED', 'EXPIRED')),
    requested_at timestamptz NOT NULL DEFAULT now(),
    accepted_at timestamptz,
    revoked_at timestamptz,
    expired_at timestamptz,
    cancelled_at timestamptz,
    UNIQUE (event_id, shopper_user_id),
    CHECK (location_visibility <> 'RSVP_ACCEPTED' OR status = 'ACCEPTED')
);
CREATE INDEX rsvps_shopper_user_id_idx ON rsvps(shopper_user_id);

CREATE TABLE blocks (
    blocker_user_id uuid NOT NULL REFERENCES users(id),
    blocked_user_id uuid NOT NULL REFERENCES users(id),
    reason_category text,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (blocker_user_id, blocked_user_id),
    CHECK (blocker_user_id <> blocked_user_id)
);
CREATE INDEX blocks_blocked_user_id_idx ON blocks(blocked_user_id);

-- Sensitive: report details, identities and moderation notes require restricted access.
CREATE TABLE reports (
    id uuid PRIMARY KEY,
    reporter_user_id uuid NOT NULL REFERENCES users(id),
    target_type text NOT NULL CHECK (target_type IN ('EVENT', 'USER', 'PHOTO', 'RSVP', 'MESSAGE')),
    target_id uuid NOT NULL,
    reason text NOT NULL,
    details text,
    status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'IN_REVIEW', 'RESOLVED', 'DISMISSED')),
    assigned_reviewer_id uuid REFERENCES users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX reports_reporter_user_id_idx ON reports(reporter_user_id);
CREATE INDEX reports_assigned_reviewer_id_idx ON reports(assigned_reviewer_id);
CREATE INDEX reports_status_created_at_idx ON reports(status, created_at);

CREATE TABLE moderation_actions (
    id uuid PRIMARY KEY,
    report_id uuid NOT NULL REFERENCES reports(id),
    reviewer_user_id uuid NOT NULL REFERENCES users(id),
    action_type text NOT NULL,
    notes text,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX moderation_actions_report_id_idx ON moderation_actions(report_id);
CREATE INDEX moderation_actions_reviewer_user_id_idx ON moderation_actions(reviewer_user_id);

-- Sensitive: metadata must be minimal and never contain addresses or request bodies.
CREATE TABLE sensitive_audit_logs (
    id uuid PRIMARY KEY,
    actor_user_id uuid REFERENCES users(id),
    subject_user_id uuid REFERENCES users(id),
    event_id uuid REFERENCES yard_sale_events(id),
    action_type text NOT NULL,
    request_id text,
    metadata jsonb NOT NULL DEFAULT '{}',
    created_at timestamptz NOT NULL DEFAULT now(),
    delete_after timestamptz
);
CREATE INDEX sensitive_audit_logs_actor_user_id_idx ON sensitive_audit_logs(actor_user_id);
CREATE INDEX sensitive_audit_logs_subject_user_id_idx ON sensitive_audit_logs(subject_user_id);
CREATE INDEX sensitive_audit_logs_event_id_idx ON sensitive_audit_logs(event_id);
CREATE INDEX sensitive_audit_logs_delete_after_idx ON sensitive_audit_logs(delete_after);

-- This projection contains only public event and approximate-location fields. It is
-- not a grant of access and does not replace authorization or input validation.
CREATE VIEW public_event_previews AS
SELECT e.id, e.title, e.description, e.starts_at, e.ends_at, e.status,
       p.display_name AS host_display_name, p.trust_signals AS host_trust_signals,
       l.neighborhood, l.city, l.region, l.area_description, l.distance_label,
       l.approximate_geography
FROM yard_sale_events e
JOIN user_profiles p ON p.user_id = e.host_user_id
JOIN event_public_locations l ON l.event_id = e.id
WHERE e.status = 'PUBLISHED';
