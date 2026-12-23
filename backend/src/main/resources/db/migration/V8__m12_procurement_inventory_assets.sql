-- Phase 2 wave 3, part 1: M12 Procurement, Inventory and Assets.
-- Flow: purchase request (department) -> HOD approval -> purchase order (vendor) -> goods receipt
--       -> consumables enter stock, assets are tagged one per unit into the asset register.
INSERT INTO app_role (code, name, description) VALUES
 ('STORES', 'Stores and Purchase Officer', 'Raises purchase orders, receives goods, issues stock and keeps the asset register')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE vendor (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(30)  NOT NULL UNIQUE,
    name        VARCHAR(200) NOT NULL,
    gstin       VARCHAR(20),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE inventory_item (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(30)  NOT NULL UNIQUE,
    name        VARCHAR(200) NOT NULL,
    unit        VARCHAR(20)  NOT NULL,
    kind        VARCHAR(20)  NOT NULL CHECK (kind IN ('CONSUMABLE','ASSET')),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE purchase_request (
    id             BIGSERIAL PRIMARY KEY,
    request_no     VARCHAR(30)  NOT NULL UNIQUE,
    department_id  BIGINT       NOT NULL REFERENCES department(id),
    purpose        VARCHAR(300) NOT NULL,
    status         VARCHAR(20)  NOT NULL DEFAULT 'SUBMITTED' CHECK (status IN ('SUBMITTED','APPROVED','REJECTED','ORDERED')),
    requested_by   VARCHAR(60)  NOT NULL,
    decided_by     VARCHAR(60),
    decided_at     TIMESTAMPTZ,
    decision_note  VARCHAR(300),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (decided_by IS NULL OR decided_by <> requested_by)
);

CREATE TABLE purchase_request_line (
    id                   BIGSERIAL PRIMARY KEY,
    request_id           BIGINT        NOT NULL REFERENCES purchase_request(id),
    item_id              BIGINT        NOT NULL REFERENCES inventory_item(id),
    quantity             INT           NOT NULL CHECK (quantity > 0),
    estimated_unit_cost  NUMERIC(12,2) NOT NULL CHECK (estimated_unit_cost >= 0),
    UNIQUE (request_id, item_id)
);

CREATE TABLE purchase_order (
    id          BIGSERIAL PRIMARY KEY,
    po_no       VARCHAR(30)   NOT NULL UNIQUE,
    request_id  BIGINT        NOT NULL UNIQUE REFERENCES purchase_request(id),
    vendor_id   BIGINT        NOT NULL REFERENCES vendor(id),
    status      VARCHAR(20)   NOT NULL DEFAULT 'ISSUED' CHECK (status IN ('ISSUED','PARTLY_RECEIVED','RECEIVED')),
    total       NUMERIC(12,2) NOT NULL CHECK (total >= 0),
    created_by  VARCHAR(60)   NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE TABLE purchase_order_line (
    id          BIGSERIAL PRIMARY KEY,
    order_id    BIGINT        NOT NULL REFERENCES purchase_order(id),
    item_id     BIGINT        NOT NULL REFERENCES inventory_item(id),
    quantity    INT           NOT NULL CHECK (quantity > 0),
    unit_price  NUMERIC(12,2) NOT NULL CHECK (unit_price >= 0),
    received    INT           NOT NULL DEFAULT 0 CHECK (received >= 0),
    UNIQUE (order_id, item_id),
    CHECK (received <= quantity)
);

CREATE TABLE goods_receipt (
    id           BIGSERIAL PRIMARY KEY,
    grn_no       VARCHAR(30)  NOT NULL UNIQUE,
    order_id     BIGINT       NOT NULL REFERENCES purchase_order(id),
    received_on  DATE         NOT NULL,
    received_by  VARCHAR(60)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE goods_receipt_line (
    id             BIGSERIAL PRIMARY KEY,
    receipt_id     BIGINT NOT NULL REFERENCES goods_receipt(id),
    order_line_id  BIGINT NOT NULL REFERENCES purchase_order_line(id),
    quantity       INT    NOT NULL CHECK (quantity > 0)
);

-- Stock moves are append-only; the balance is their sum and may never go below zero.
CREATE TABLE stock_movement (
    id             BIGSERIAL PRIMARY KEY,
    item_id        BIGINT       NOT NULL REFERENCES inventory_item(id),
    quantity       INT          NOT NULL CHECK (quantity <> 0),
    kind           VARCHAR(20)  NOT NULL CHECK (kind IN ('RECEIPT','ISSUE')),
    receipt_id     BIGINT       REFERENCES goods_receipt(id),
    department_id  BIGINT       REFERENCES department(id),
    note           VARCHAR(300),
    created_by     VARCHAR(60)  NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK ((kind = 'RECEIPT') = (quantity > 0))
);

CREATE TABLE asset (
    id                  BIGSERIAL PRIMARY KEY,
    tag                 VARCHAR(30)   NOT NULL UNIQUE,
    item_id             BIGINT        NOT NULL REFERENCES inventory_item(id),
    receipt_id          BIGINT        NOT NULL REFERENCES goods_receipt(id),
    cost                NUMERIC(12,2) NOT NULL CHECK (cost >= 0),
    department_id       BIGINT        NOT NULL REFERENCES department(id),
    custodian_id        BIGINT        REFERENCES app_user(id),
    location            VARCHAR(100),
    status              VARCHAR(20)   NOT NULL DEFAULT 'IN_USE' CHECK (status IN ('IN_USE','UNDER_REPAIR','DISPOSED')),
    disposed_on         DATE,
    disposal_reason     VARCHAR(300),
    created_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK ((status = 'DISPOSED') = (disposed_on IS NOT NULL))
);

CREATE TABLE asset_event (
    id          BIGSERIAL PRIMARY KEY,
    asset_id    BIGINT       NOT NULL REFERENCES asset(id),
    event       VARCHAR(20)  NOT NULL CHECK (event IN ('RECEIVED','TRANSFERRED','REPAIR','RETURNED','DISPOSED')),
    detail      VARCHAR(300) NOT NULL,
    created_by  VARCHAR(60)  NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_stock_item ON stock_movement(item_id);
CREATE INDEX idx_asset_department ON asset(department_id);
CREATE INDEX idx_asset_event_asset ON asset_event(asset_id);

CREATE OR REPLACE FUNCTION forbid_record_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME;
END $$ LANGUAGE plpgsql;
CREATE TRIGGER trg_stock_append_only BEFORE UPDATE OR DELETE ON stock_movement FOR EACH ROW EXECUTE FUNCTION forbid_record_change();
CREATE TRIGGER trg_grn_line_append_only BEFORE UPDATE OR DELETE ON goods_receipt_line FOR EACH ROW EXECUTE FUNCTION forbid_record_change();
CREATE TRIGGER trg_asset_event_append_only BEFORE UPDATE OR DELETE ON asset_event FOR EACH ROW EXECUTE FUNCTION forbid_record_change();

CREATE OR REPLACE FUNCTION check_stock_balance() RETURNS trigger AS $$
DECLARE bal INT;
BEGIN
    PERFORM pg_advisory_xact_lock(NEW.item_id);
    SELECT COALESCE(SUM(quantity), 0) INTO bal FROM stock_movement WHERE item_id = NEW.item_id;
    IF bal + NEW.quantity < 0 THEN
        RAISE EXCEPTION 'stock for item % would fall below zero (balance %, move %)', NEW.item_id, bal, NEW.quantity;
    END IF;
    RETURN NEW;
END $$ LANGUAGE plpgsql;
CREATE TRIGGER trg_stock_balance BEFORE INSERT ON stock_movement FOR EACH ROW EXECUTE FUNCTION check_stock_balance();
