package com.miao.maidtools;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;

/**
 * Draws a glowing outline around the block the maid is currently going for, plus a small marker
 * above it, so the player can see what she is targeting.
 */
public final class TargetHighlighter {

    private static final int SAMPLES_PER_EDGE = 3;

    private TargetHighlighter() {
    }

    public static void highlight(ServerLevel level, BlockPos pos) {
        outline(pos,(x,y,z)->level.sendParticles(ParticleTypes.GLOW,x,y,z,1,0,0,0,0));
    }

    interface Point { void draw(double x,double y,double z); }
    static void outline(BlockPos pos,Point effect) {
        double baseX = pos.getX();
        double baseY = pos.getY();
        double baseZ = pos.getZ();

        // 12 edges of the block: 3 axes x 4 edge positions x (SAMPLES_PER_EDGE + 1) points.
        for (int axis = 0; axis < 3; axis++) {
            for (int a = 0; a <= 1; a++) {
                for (int b = 0; b <= 1; b++) {
                    for (int i = 0; i <= SAMPLES_PER_EDGE; i++) {
                        double t = (double) i / SAMPLES_PER_EDGE;
                        double x = baseX;
                        double y = baseY;
                        double z = baseZ;
                        if (axis == 0) {
                            x += t;
                            y += a;
                            z += b;
                        } else if (axis == 1) {
                            x += a;
                            y += t;
                            z += b;
                        } else {
                            x += a;
                            y += b;
                            z += t;
                        }
                        effect.draw(x,y,z);
                    }
                }
            }
        }

        // Floating marker above the block so it is visible from further away.
        for (int i = 0; i < 3; i++) {
            effect.draw(baseX + 0.5, baseY + 1.2 + i * 0.25, baseZ + 0.5);
        }
    }
}
