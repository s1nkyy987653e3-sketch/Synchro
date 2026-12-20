package net.synchro.mod.mixin;

import net.minecraft.entity.decoration.Brightness;
import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.util.math.AffineTransformation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(DisplayEntity.class)
public interface DisplayEntityAccessor {
    @Invoker("setTransformation") void synchro$setTransformation(AffineTransformation value);
    @Invoker("setInterpolationDuration") void synchro$setInterpolationDuration(int value);
    @Invoker("setStartInterpolation") void synchro$setStartInterpolation(int value);
    @Invoker("setDisplayWidth") void synchro$setDisplayWidth(float value);
    @Invoker("setDisplayHeight") void synchro$setDisplayHeight(float value);
    @Invoker("setBrightness") void synchro$setBrightness(Brightness value);
}
