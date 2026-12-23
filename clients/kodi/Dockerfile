# Apollo's Crib for Kodi. Context is clients/kodi.
#
#   # The add-on's zip, into ./out
#   podman build -f Dockerfile --target kodi-export --output type=local,dest=out .
#
#   # The add-on run in Debian's Kodi against a local Mosquitto, into ./out
#   podman build -f Dockerfile --target kodi-test-export --output type=local,dest=out .

FROM debian:trixie-slim AS kodi-package
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends python3 zip \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /src
COPY . .
# The pure-Python parts, outside Kodi, before anything is packed.
RUN python3 -m unittest discover -s tests -v
RUN version=$(python3 -c "import xml.etree.ElementTree as e; print(e.parse('service.apollos.crib/addon.xml').getroot().get('version'))") \
    && mkdir /zips && find service.apollos.crib -name __pycache__ -prune -exec rm -rf {} + \
    && zip -qr "/zips/service.apollos.crib-$version.zip" service.apollos.crib

FROM scratch AS kodi-export
COPY --from=kodi-package /zips/ /

FROM debian:trixie AS kodi-test
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
        kodi xvfb xauth x11-apps netpbm python3 mosquitto mosquitto-clients libgl1-mesa-dri \
    && rm -rf /var/lib/apt/lists/* \
    && printf 'listener 1883 127.0.0.1\nallow_anonymous true\n' > /etc/mosquitto/anonymous.conf
COPY service.apollos.crib /root/.kodi/addons/service.apollos.crib
COPY tools/kodi-test.py /opt/
RUN python3 /opt/kodi-test.py /out

FROM scratch AS kodi-test-export
COPY --from=kodi-test /out /
