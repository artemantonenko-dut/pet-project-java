CREATE TABLE IF NOT EXISTS schedule_items (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(100) NOT NULL,
    planned_date DATE NOT NULL,
    start_time TIME NOT NULL,
    duration_minutes INTEGER NOT NULL CHECK (duration_minutes > 0),
    category VARCHAR(20) NOT NULL,
    custom_category VARCHAR(50),
    note VARCHAR(250)
);

CREATE TABLE IF NOT EXISTS custom_categories (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(50) UNIQUE NOT NULL
);
