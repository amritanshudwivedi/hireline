-- The demo runs on its own database, so loading demo data (--seed-demo empties every table) never touches your
-- working data in the main one. Runs only when the Postgres volume is first created; on an existing volume, create
-- it once by hand (README, "Demo data").
CREATE DATABASE hireline_demo;
