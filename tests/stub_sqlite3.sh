#!/bin/sh
# Stands in for the one question that server_session.sh has for the database: the name of the account.
exec tail -n 1 data/auth.db 2>/dev/null
