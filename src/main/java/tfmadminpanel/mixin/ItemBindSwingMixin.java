package tfmadminpanel.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tfmadminpanel.ItemBinds;

/** Left-clicking at nothing, for {@link ItemBinds}. */
@Mixin(Minecraft.class)
public abstract class ItemBindSwingMixin {
    @Inject(method = "startAttack", at = @At("HEAD"))
    private void tfm$swing(CallbackInfoReturnable<Boolean> cir) {
        HitResult hit = Minecraft.getInstance().hitResult;
        if (hit != null && hit.getType() == HitResult.Type.MISS) ItemBinds.fire(ItemBinds.Trigger.HIT_AIR, ItemBinds.Target.NONE);
    }
}
