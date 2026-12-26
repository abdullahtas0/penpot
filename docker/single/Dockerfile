# The six parts of Penpot in one machine. The base is the image of the database,
# and the others keep their whole file system under /k, each one entered with chroot.
# The compiled files of this branch (bundles/, made by build.sh) go over the official images.
ARG VER=2.20.0
FROM docker.io/valkey/valkey:8.1.13-alpine AS valkey

FROM docker.io/penpotapp/mcp:${VER} AS mcp
COPY --chown=node:node bundles/mcp/ /opt/penpot/mcp/

FROM docker.io/penpotapp/backend:${VER} AS backend
COPY --chown=penpot:penpot bundles/backend/penpot.jar /opt/penpot/backend/penpot.jar

FROM docker.io/penpotapp/exporter:${VER} AS exporter
COPY --chown=penpot:penpot bundles/exporter/ /opt/penpot/exporter/

FROM docker.io/penpotapp/frontend:${VER} AS frontend
USER root
# The plugins, the fonts and config.js of the official image stay as they are
RUN cd /var/www/app && find js -type f ! -name config.js -delete && rm -rf css images wasm-playground
COPY --chown=1001:0 bundles/frontend/ /var/www/app/
RUN mv /var/www/app/csp-script-hashes.txt /etc/nginx/csp-script-hashes.txt; \
    chown -R 1001:0 /var/www /etc/nginx/csp-script-hashes.txt; \
    chmod -R g+w /var/www /etc/nginx/csp-script-hashes.txt

FROM docker.io/library/postgres:15.20-alpine
COPY --from=valkey / /k/valkey/
COPY --from=mcp / /k/mcp/
COPY --from=backend / /k/backend/
COPY --from=frontend / /k/frontend/
COPY --from=exporter / /k/exporter/
COPY start.sh /start.sh
ENTRYPOINT ["/bin/bash", "/start.sh"]
