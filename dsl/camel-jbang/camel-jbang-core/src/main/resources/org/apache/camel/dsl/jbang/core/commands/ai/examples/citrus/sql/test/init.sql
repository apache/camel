CREATE TABLE orders (id SERIAL PRIMARY KEY, item VARCHAR(100), processed BOOLEAN DEFAULT false);
INSERT INTO orders (item) VALUES ('camel mug');
