FROM debian@sha256:ce37a7687975666b0c8a9df65d81d466f03c8bc7296f4e1d36ecc5e4a592e0e7
RUN rm -f /etc/apt/sources.list.d/* \
 && echo 'deb [check-valid-until=no] http://snapshot.debian.org/archive/debian/20261219T000000Z/ trixie main' > /etc/apt/sources.list \
 && apt-get -o Acquire::Retries=3 update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends libicu76 libssl3t64 libstdc++6 libgssapi-krb5-2 libatomic1 zlib1g sqlite3 \
 && dpkg-query -W > /etc/e4a-packages.txt && rm -rf /var/lib/apt/lists/* /var/log/* \
 && mkdir -p /session /opt/exile
COPY LocalExile/ /opt/exile/
COPY probe.sh /opt/probe.sh
WORKDIR /opt/exile
CMD ["/bin/sh","/opt/probe.sh"]
