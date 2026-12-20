FROM e4-wine:local
COPY renderer/ /opt/renderer/
COPY e4/ /opt/e4/
COPY probe.sh /opt/probe.sh
RUN mkdir -p /session /prefix /tmp && chmod 1777 /tmp && ldd /opt/renderer/lib/libvulkan_freedreno.so >/opt/e4/driver-libs && ! grep -q 'not found' /opt/e4/driver-libs
CMD ["/bin/bash", "/opt/probe.sh", "device"]
