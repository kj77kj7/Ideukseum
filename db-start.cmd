@echo off
rem Local PostgreSQL (pgvector) start. Run this before the benefit-calc server.
"C:\Users\JangKyoungJun\pgsql\bin\pg_ctl.exe" -D "C:\Users\JangKyoungJun\pgsql-data" -l "C:\Users\JangKyoungJun\pgsql-data\server.log" -o "-p 5432" start
