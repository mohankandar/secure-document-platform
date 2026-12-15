@echo off
rem Task 0350: deletes every worker-trace run folder under C:\dev\lexavault\trace (or LV_TRACE_ROOT) not marked "keep".
rem Nothing outside the trace root is ever deleted.
node "%~dp0owner-run.mjs" --clear-traces
