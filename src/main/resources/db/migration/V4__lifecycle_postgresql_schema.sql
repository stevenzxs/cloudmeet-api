CREATE TABLE lifecycle_event (
    source TEXT NOT NULL,
    epoch TEXT NOT NULL,
    event_id TEXT NOT NULL,
    instance TEXT NOT NULL,
    sequence INTEGER NOT NULL CHECK (sequence > 0),
    payload TEXT NOT NULL,
    received_at BIGINT NOT NULL,
    PRIMARY KEY (source, epoch, event_id),
    UNIQUE (source, epoch, instance, sequence)
);

CREATE TABLE lifecycle_instance (
    source TEXT NOT NULL,
    epoch TEXT NOT NULL,
    instance TEXT NOT NULL,
    identity TEXT NOT NULL,
    sequence INTEGER NOT NULL CHECK (sequence > 0),
    state TEXT NOT NULL CHECK (state IN ('observed-created', 'destroyed')),
    PRIMARY KEY (source, epoch, instance)
);
