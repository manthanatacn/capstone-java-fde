-- local-setup only: demo sign-ins for the seed customers in data.sql, plus one operations user.
-- Passwords are stored as BCrypt hashes ({bcrypt} prefix for Spring's DelegatingPasswordEncoder).
--   customers: Demo@1234      ops.desk@example.com: Ops@1234
INSERT INTO user_credentials (email, password_hash, role, full_name)
SELECT c.email, '{bcrypt}$2a$10$zsYhy39HhGD5neLohwsSpOEExi4hAmONz0sstpKa5lO.QxxzhCR2m', 'CUSTOMER', c.customer_name
FROM customers c
ON CONFLICT (email) DO NOTHING;

INSERT INTO user_credentials (email, password_hash, role, full_name)
VALUES ('ops.desk@example.com', '{bcrypt}$2a$10$yOclj2AZu5aE00CQFJ0mquXuXlLfxrhkO8J11d5cM0qXBLYaRh2au', 'STAFF', 'Operations Desk')
ON CONFLICT (email) DO NOTHING;
