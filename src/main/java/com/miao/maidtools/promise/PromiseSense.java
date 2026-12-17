package com.miao.maidtools.promise;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.PromiseBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.biome.Biome;

/** Builds the verifiable world snapshot for one maid from live entities. */
public final class PromiseSense {
    private PromiseSense() {}

    public static PromiseWorld snapshot(EntityMaid m, ServerPlayer owner) {
        if (m == null) return new PromiseWorld("clear", "day", false, Double.POSITIVE_INFINITY, "");
        var level = m.level();
        BlockPos pos = m.blockPosition();
        String weather = "clear";
        if (level.isRaining()) {
            Biome.Precipitation precipitation = level.getBiome(pos).value().getPrecipitationAt(pos);
            if (precipitation == Biome.Precipitation.SNOW) weather = "snow";
            else if (precipitation == Biome.Precipitation.RAIN) weather = "rain";
        }
        String time = PromisePredicates.timeOf(level.getDayTime());
        boolean sameLevel = owner != null && owner.level() == level && owner.isAlive() && m.isAlive();
        double distance = sameLevel ? Math.sqrt(m.distanceToSqr(owner)) : Double.POSITIVE_INFINITY;
        boolean together = sameLevel && distance <= 10 && !owner.isSpectator();
        String siteKey = "";
        if (sameLevel) {
            String dim = level.dimension().location().toString();
            for (CompoundTag site : PromiseBridge.sites(m)) {
                if (!dim.equals(site.getString("dim"))) continue;
                BlockPos sitePos = BlockPos.of(site.getLong("pos"));
                if (sitePos.distSqr(pos) <= 64 && sitePos.distSqr(owner.blockPosition()) <= 64) {
                    siteKey = String.valueOf(site.getLong("time"));
                    break;
                }
            }
        }
        return new PromiseWorld(weather, time, together, distance, siteKey);
    }
}
