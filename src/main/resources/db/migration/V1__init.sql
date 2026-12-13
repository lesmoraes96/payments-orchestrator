create table payments (
    id               uuid                     primary key,
    idempotency_key  varchar(100)             not null unique,
    request_hash     varchar(64)              not null,
    amount_minor     bigint                   not null,
    currency         varchar(3)               not null,
    status           varchar(20)              not null,
    failure_reason   varchar(100),
    version          bigint                   not null,
    created_at       timestamp with time zone not null,
    updated_at       timestamp with time zone not null
);

create index idx_payments_status on payments (status);

create table outbox_events (
    id            uuid                     primary key,
    aggregate_id  uuid                     not null,
    event_type    varchar(50)              not null,
    payload       text                     not null,
    created_at    timestamp with time zone not null,
    published_at  timestamp with time zone
);

create index idx_outbox_unpublished on outbox_events (created_at) where published_at is null;
