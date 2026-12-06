#!/bin/sh
set -eu
jars="$(CDPATH= cd -- "$1" && pwd)"
cd "$(dirname "$0")"
sh verify-dependencies.sh "$jars"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
javac -d "$tmp" -classpath "$jars/*" BcHybridHandshake.java HostClient.java
cc -std=c11 -Wall -Wextra -Werror $(pkg-config --cflags openssl) host-server.c \
    -o "$tmp/server" $(pkg-config --libs openssl)
python3 verify.py "$(command -v java)" "$tmp:$jars/*" "$tmp/server"
