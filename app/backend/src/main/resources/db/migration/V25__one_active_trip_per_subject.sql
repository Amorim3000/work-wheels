-- Q-23: an employee may have one active or overdue trip across the platform.
CREATE UNIQUE INDEX uq_trip_active_subject ON trip(subject)
    WHERE status IN ('IN_PROGRESS', 'OVERDUE');
