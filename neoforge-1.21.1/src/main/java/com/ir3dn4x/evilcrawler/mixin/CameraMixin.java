package com.ir3dn4x.evilcrawler.mixin;

import com.ir3dn4x.evilcrawler.client.ClientSetup;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Evil.View for Minecraft: while a crawler is eating you, or you are driving one, the camera orbits it
 * or follows it from behind (cl_struggle.lua's Devoured and PilotView). Only hooks in while that's so.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot, float roll);

    @Inject(method = "setup", at = @At("TAIL"))
    private void evilcrawler$view(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partial, CallbackInfo ci) {
        Object[] v = ClientSetup.view(partial);
        if (v == null) return;
        setRotation((float) v[1], (float) v[2], 0);
        setPosition((Vec3) v[0]);
    }
}
