package io.github.alittlemorecraft.endurance.compat.mixin.punchy;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.alittlemorecraft.endurance.hook.HookItem;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "punchy.client.render.ToolKindResolver", remap = false)
abstract class PunchyHookKindMixin {
  // Both the hand and the grip are derived from Punchy's display kind. Keep gameplay tags intact.
  @WrapOperation(
      method =
          "resolveItemKind(Lnet/minecraft/world/item/ItemStack;"
              + "Lpunchy/client/renderer/layer/VanillaFirstPersonItemLayer$ToolKind;)"
              + "Lpunchy/client/renderer/layer/VanillaFirstPersonItemLayer$ToolKind;",
      at =
          @At(
              value = "INVOKE",
              target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/tags/TagKey;)Z"))
  private static boolean endurance$hookGrip(
      ItemStack stack, TagKey<Item> tag, Operation<Boolean> original) {
    return (tag == ItemTags.SWORDS && stack.getItem() instanceof HookItem)
        || original.call(stack, tag);
  }
}
