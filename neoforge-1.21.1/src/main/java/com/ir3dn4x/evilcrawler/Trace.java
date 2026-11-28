package com.ir3dn4x.evilcrawler;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * util.TraceLine for Minecraft. In Garry's Mod the crawler's own trace (ENT:Trace) skips players,
 * NPCs, ragdolls and debris, so it only ever meets the world and props; in Minecraft that is blocks.
 * MASK_SOLID is a block's collision shape, MASK_OPAQUE its visual shape (glass and barriers let sight
 * through), MASK_SOLID_BRUSHONLY is the same as solid here.
 */
public final class Trace {
    private Trace() {}

    public enum Mask { SOLID, OPAQUE }

    /** The fields of a Garry's Mod trace result that the port reads. */
    public static final class Hit {
        public boolean hit, startSolid, noDraw;
        public Vec3 start, end, pos, normal = M.UP;
        public double fraction = 1;
        public BlockPos block;
        public BlockState state;

        public boolean isDoor() {
            return state != null && isDoorBlock(state);
        }

        /** The doors that swing: a crawler can't grip them (SWINGS). */
        public boolean isSwinging() {
            return state != null && (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof FenceGateBlock);
        }
    }

    public static boolean isDoorBlock(BlockState s) {
        return s.getBlock() instanceof DoorBlock || s.getBlock() instanceof TrapDoorBlock || s.getBlock() instanceof FenceGateBlock;
    }

    public static Hit line(BlockGetter level, Vec3 from, Vec3 to) {
        return line(level, from, to, Mask.SOLID);
    }

    public static Hit line(BlockGetter level, Vec3 from, Vec3 to, Mask mask) {
        Hit h = new Hit();
        h.start = from;
        h.end = to;
        h.pos = to;
        if (from.distanceToSqr(to) < 1e-10) return h;
        ClipContext ctx = new ClipContext(from, to, mask == Mask.OPAQUE ? ClipContext.Block.VISUAL : ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE, CollisionContext.empty());
        BlockHitResult r = level.clip(ctx);
        if (r.getType() == HitResult.Type.MISS) return h;
        h.hit = true;
        h.pos = r.getLocation();
        h.normal = Vec3.atLowerCornerOf(r.getDirection().getNormal());
        h.block = r.getBlockPos();
        h.state = level.getBlockState(h.block);
        h.startSolid = r.isInside();
        h.fraction = from.distanceTo(h.pos) / from.distanceTo(to);
        h.noDraw = h.state.is(Blocks.BARRIER) || h.state.is(Blocks.LIGHT);
        if (h.startSolid) {
            h.pos = from;
            h.fraction = 0;
        }
        return h;
    }

    /** util.PointContents(at) has water (or slime) in it: inside a water block, under its surface. */
    public static boolean wet(Level level, Vec3 at) {
        BlockPos p = BlockPos.containing(at);
        FluidState f = level.getFluidState(p);
        if (f.isEmpty() || !(f.is(FluidTags.WATER) || f.is(FluidTags.LAVA))) return false;
        return at.y <= p.getY() + f.getHeight(level, p) + 1e-3;
    }
}
