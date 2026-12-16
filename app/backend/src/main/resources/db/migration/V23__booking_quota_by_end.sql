-- Quota reads look only at bookings that end after the requested start. The GiST index booking_quota cannot serve them:
-- under row-level security its && operator is not leakproof, so every past booking of the department was read (WW-29).
CREATE INDEX booking_department_quota_end
    ON booking (department_id, quota_end)
    WHERE status IN ('CONFIRMED', 'STARTED');
