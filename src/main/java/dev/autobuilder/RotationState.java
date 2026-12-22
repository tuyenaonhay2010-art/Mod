package dev.autobuilder;

import net.minecraft.core.Direction;

/** Hướng "mặt" mong muốn của khối (hopper, piston, observer...). Port từ EasyRedstone. */
public enum RotationState {
    AUTO("Auto", null),
    DOWN("Down", Direction.DOWN),
    UP("Up", Direction.UP),
    NORTH("North", Direction.NORTH),
    SOUTH("South", Direction.SOUTH),
    WEST("West", Direction.WEST),
    EAST("East", Direction.EAST);

    public final String displayName;
    public final Direction direction;

    RotationState(String displayName, Direction direction) {
        this.displayName = displayName;
        this.direction = direction;
    }

    public RotationState next() {
        RotationState[] v = values();
        return v[(ordinal() + 1) % v.length];
    }

    /** Hướng nhìn cần có để khối quay mặt về direction (nhìn ngược lại với direction). */
    public float getSpoofYaw(float current) {
        if (direction == null) return current;
        return switch (direction.getOpposite()) {
            case NORTH -> 180.0F;
            case SOUTH -> 0.0F;
            case WEST -> 90.0F;
            case EAST -> -90.0F;
            default -> current;
        };
    }

    public float getSpoofPitch(float current) {
        if (direction == null) return current;
        return switch (direction.getOpposite()) {
            case UP -> -90.0F;
            case DOWN -> 90.0F;
            default -> 0.0F;
        };
    }

    public RotationState getOpposite() {
        return switch (this) {
            case AUTO -> AUTO;
            case DOWN -> UP;
            case UP -> DOWN;
            case NORTH -> SOUTH;
            case SOUTH -> NORTH;
            case WEST -> EAST;
            case EAST -> WEST;
        };
    }
}
