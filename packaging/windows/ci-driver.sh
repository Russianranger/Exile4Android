#!/usr/bin/env bash
# The test host has no Adreno. Build a software Vulkan ICD matching the Turnip
# version strictly for CI, without adding LLVM tooling to the handheld ZIP.
set -euo pipefail
work=$1
sed '/^FROM scratch AS renderer/,$d' "$work/renderer/renderer-runtime/Dockerfile" > "$work/ci.Dockerfile"
cat >> "$work/ci.Dockerfile" <<'DOCKER'
RUN apt-get update && apt-get install -y --no-install-recommends llvm-15-dev libdrm-dev libzstd-dev libelf-dev libxrandr-dev libxext-dev libxfixes-dev
RUN PATH=/usr/lib/llvm-15/bin:$PATH LLVM_CONFIG=/usr/bin/llvm-config-15 meson setup /swbuild /src/mesa-25.2.8 \
    --buildtype=release --wrap-mode=nofallback -Db_ndebug=true -Dplatforms=x11 \
    -Dvulkan-drivers=swrast -Dgallium-drivers=llvmpipe -Dllvm=enabled -Dshared-llvm=enabled \
    -Dglx=disabled -Degl=disabled -Dgles1=disabled -Dgles2=disabled -Dopengl=false \
    -Dgbm=disabled -Dbuild-tests=false -Dvalgrind=disabled \
 && ninja -C /swbuild -j3 src/gallium/targets/lavapipe/libvulkan_lvp.so \
 && cp /swbuild/src/gallium/targets/lavapipe/libvulkan_lvp.so /renderer/lib/ \
 && sed 's/libvulkan_freedreno/libvulkan_lvp/' /renderer/turnip_icd.json > /renderer/software.json
FROM scratch
COPY --from=builder /renderer/lib/libvulkan_lvp.so /lib/
COPY --from=builder /renderer/software.json /
DOCKER
docker build --output "type=local,dest=$work/software" -f "$work/ci.Dockerfile" "$work/renderer"
