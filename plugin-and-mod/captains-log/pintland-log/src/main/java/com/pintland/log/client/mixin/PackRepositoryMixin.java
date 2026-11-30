package com.pintland.log.client.mixin;

import com.google.common.collect.ImmutableMap;
import com.pintland.log.client.LogClient;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackCompatibility;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.flag.FeatureFlagSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Adds the server's Captain's Log asset bundle to the client's resource packs as a required pack.
 *
 * <p>Metadata is built here rather than read from pack.mcmeta, so a pack-format number that does
 * not match this Minecraft version can never stop the art from loading.
 */
@Mixin(PackRepository.class)
public abstract class PackRepositoryMixin {

    private static final String PACK_ID = "pintland_log_bundle";

    @Inject(method = "discoverAvailable", at = @At("RETURN"), cancellable = true)
    private void pintlandLog$addBundle(CallbackInfoReturnable<Map<String, Pack>> cir) {
        Minecraft mc = Minecraft.getInstance();
        // Only the client resource-pack repository, never a world's data packs.
        if (mc == null || (Object) this != mc.getResourcePackRepository()) {
            return;
        }
        Path zip = LogClient.get().bundle().activeZip();
        if (zip == null) {
            return;
        }
        Component title = Component.literal("Captain's Log assets");
        Pack pack = new Pack(
                new PackLocationInfo(PACK_ID, title, PackSource.BUILT_IN, Optional.empty()),
                new FilePackResources.FileResourcesSupplier(zip),
                new Pack.Metadata(title, PackCompatibility.COMPATIBLE, FeatureFlagSet.of(), List.of()),
                new PackSelectionConfig(true, Pack.Position.TOP, false));
        Map<String, Pack> packs = new TreeMap<>(cir.getReturnValue());
        packs.put(PACK_ID, pack);
        cir.setReturnValue(ImmutableMap.copyOf(packs)); // keeps the sorted order vanilla uses
    }
}
