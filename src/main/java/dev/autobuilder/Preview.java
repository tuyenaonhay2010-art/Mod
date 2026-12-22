package dev.autobuilder;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Xem trước bằng hạt: khung bao quanh công trình, 3 cạnh tại góc gốc có màu riêng để căn hướng,
 * và (tuỳ chọn) chấm tại từng khối còn thiếu ở gần người chơi. Chỉ hiện trong khoảng ~32 ô quanh bạn.
 */
final class Preview {
    private static int timer;

    private Preview() {}

    static void tick(Minecraft mc, Config cfg, Schematic s) {
        if (s == null || !cfg.showPreview || mc.level == null || mc.player == null) return;
        if (++timer % 20 != 0) return;
        BlockPos o = cfg.originSet ? new BlockPos(cfg.originX, cfg.originY, cfg.originZ) : mc.player.blockPosition();
        Vec3 me = mc.player.position();
        double x0 = o.getX(), y0 = o.getY(), z0 = o.getZ();
        double x1 = x0 + s.sizeX, y1 = y0 + s.sizeY, z1 = z0 + s.sizeZ;

        double total = 4 * (s.sizeX + s.sizeY + s.sizeZ);
        double step = Math.max(1.0, Math.ceil(total / 260.0));
        ParticleOptions white = ParticleTypes.END_ROD;
        ParticleOptions red = ParticleTypes.FLAME;          // cạnh +X từ góc gốc
        ParticleOptions blue = ParticleTypes.SOUL_FIRE_FLAME; // cạnh +Z từ góc gốc
        ParticleOptions green = ParticleTypes.HAPPY_VILLAGER; // cạnh +Y từ góc gốc

        for (double y : new double[]{y0, y1})
            for (double z : new double[]{z0, z1})
                edge(mc, me, x0, y, z, x1, y, z, step, (y == y0 && z == z0) ? red : white);
        for (double y : new double[]{y0, y1})
            for (double x : new double[]{x0, x1})
                edge(mc, me, x, y, z0, x, y, z1, step, (y == y0 && x == x0) ? blue : white);
        for (double x : new double[]{x0, x1})
            for (double z : new double[]{z0, z1})
                edge(mc, me, x, y0, z, x, y1, z, step, (x == x0 && z == z0) ? green : white);

        if (cfg.previewBlocks) {
            int emitted = 0;
            for (var e : s.blocks.entrySet()) {
                BlockPos p = e.getKey().offset(o);
                double dx = p.getX() + 0.5 - me.x, dy = p.getY() + 0.5 - me.y, dz = p.getZ() + 0.5 - me.z;
                if (dx * dx + dy * dy + dz * dz > 18 * 18) continue;
                BlockState have = mc.level.getBlockState(p);
                if (Actions.matches(have, e.getValue())) continue;
                mc.level.addParticle(white, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 0, 0, 0);
                if (++emitted >= 300) break;
            }
        }
    }

    private static void edge(Minecraft mc, Vec3 me, double ax, double ay, double az,
                             double bx, double by, double bz, double step, ParticleOptions type) {
        double len = Math.max(Math.abs(bx - ax), Math.max(Math.abs(by - ay), Math.abs(bz - az)));
        int n = (int) Math.max(1, Math.round(len / step));
        for (int i = 0; i <= n; i++) {
            double t = i / (double) n;
            double x = ax + (bx - ax) * t, y = ay + (by - ay) * t, z = az + (bz - az) * t;
            double dx = x - me.x, dy = y - me.y, dz = z - me.z;
            if (dx * dx + dy * dy + dz * dz > 40 * 40) continue;
            mc.level.addParticle(type, x, y, z, 0, 0, 0);
        }
    }
}
