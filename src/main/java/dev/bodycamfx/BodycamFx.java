package dev.bodycamfx;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod(BodycamFx.ID)
public final class BodycamFx {
    public static final String ID = "bodycamfx";

    public BodycamFx() {
        if (FMLEnvironment.dist == Dist.CLIENT) ClientSetup.init();
    }
}
