# Post-composite zone preview verification

Tested source: adbb916e11a2efe480a23bcdb72aa15cb59c3e15.
Machine: on-prem-1, GTX 1050 Ti, NVIDIA 581.15, OpenGL 3.2.
Fabric 1.20.1, OpenUI 0.0.20, PacketWeave 0.1.5, Iris 1.7.6,
Sodium 0.5.12-beta.2, Complementary Reimagined r5.9.3.

The isolated singleplayer fixture used a copy of the test world.
Both runs reached ZONE_PREVIEW_RUNTIME_PASS and Gradle BUILD SUCCESSFUL.
With Iris present and shaders off, the GL query counted 9011 samples;
with Complementary actively rendering, it counted 9013. Both were
rasterized into framebuffer 1, checked against Minecraft's main target.
The screenshots show the actual retained cyan, amber and white world ribbons
plus the HUD. No particles or forced HUD-only mode were used.

- [Shaders disabled](compatibility-off-world.png)
- [Complementary enabled](compatibility-world.png)

The original fallback evidence elsewhere in this directory is historical,
not the expected behavior of this revision. These two smoke captures do
not establish performance equivalence, all-version compatibility, or
compatibility with every shader pack, OptiFine or other graphics backend.
