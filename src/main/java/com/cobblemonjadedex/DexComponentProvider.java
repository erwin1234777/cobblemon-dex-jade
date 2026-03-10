package com.cobblemonjadedex;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore;
import com.cobblemon.mod.common.api.storage.pc.PCStore;
import com.cobblemon.mod.common.api.storage.player.PlayerAdvancementData;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.pokemon.Species;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IEntityComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;
import snownee.jade.api.ui.IElement;
import snownee.jade.api.ui.IElementHelper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

public enum DexComponentProvider implements IEntityComponentProvider, IServerDataProvider<EntityAccessor> {
    INSTANCE;

    public static final ResourceLocation UID =
        ResourceLocation.fromNamespaceAndPath(CobblemonJadeDex.MOD_ID, "dex_status");

    private static final String KEY_CAUGHT = "dex_caught";
    private static final String KEY_SHINY  = "dex_shiny";
    private static final String KEY_SEEN   = "dex_seen";

    // Cached reflection field for the private totalDefeatedCounts map
    private static volatile Field defeatedCountsField = null;
    private static volatile boolean defeatedFieldChecked = false;

    @Override
    public ResourceLocation getUid() {
        return UID;
    }

    // -------------------------------------------------------------------------
    // SERVER SIDE — runs in server thread, packs data into CompoundTag
    // -------------------------------------------------------------------------
    @Override
    public void appendServerData(CompoundTag data, EntityAccessor accessor) {
        Entity entity = accessor.getEntity();
        if (!(entity instanceof PokemonEntity pokemonEntity)) return;

        Player player = accessor.getPlayer();
        if (!(player instanceof ServerPlayer serverPlayer)) return;

        Species species = pokemonEntity.getExposedSpecies();
        if (species == null) return;

        ResourceLocation speciesId = species.getResourceIdentifier();
        if (speciesId == null) return;

        boolean caught = false;
        boolean shiny  = false;

        // ── 1. Check party ──────────────────────────────────────────────────
        try {
            PlayerPartyStore party = Cobblemon.INSTANCE.getStorage().getParty(serverPlayer);
            for (Pokemon p : party) {
                if (p == null) continue;
                if (speciesId.equals(p.getSpecies().getResourceIdentifier())) {
                    caught = true;
                    if (p.getShiny()) shiny = true;
                }
            }
        } catch (Exception ignored) {}

        // ── 2. Check all PCs if not in party ────────────────────────────────
        if (!caught) {
            try {
                for (PCStore pc : Cobblemon.INSTANCE.getStorage().getPCs(serverPlayer.getUUID())) {
                    for (Pokemon p : pc) {
                        if (p == null) continue;
                        if (speciesId.equals(p.getSpecies().getResourceIdentifier())) {
                            caught = true;
                            if (p.getShiny()) shiny = true;
                        }
                    }
                    if (caught) break;
                }
            } catch (Exception ignored) {}
        }

        // ── 3. Fallback: advancement-based aspectsCollected ─────────────────
        // Catches historical captures even if the Pokémon was since released.
        boolean seen = caught;
        try {
            PlayerAdvancementData advData = Cobblemon.playerData.get(serverPlayer).getAdvancementData();
            Map<ResourceLocation, Set<String>> aspects = advData.getAspectsCollected();

            if (!caught && aspects.containsKey(speciesId)) {
                caught = true;
                if (aspects.getOrDefault(speciesId, Collections.emptySet()).contains("shiny")) {
                    shiny = true;
                }
            }

            // "Seen" = defeated in battle but never caught
            if (!seen) {
                seen = getDefeatedCount(advData, speciesId) > 0;
            }
        } catch (Exception ignored) {}

        data.putBoolean(KEY_CAUGHT, caught);
        data.putBoolean(KEY_SHINY,  shiny);
        data.putBoolean(KEY_SEEN,   seen || caught);
    }

    // -------------------------------------------------------------------------
    // CLIENT SIDE — reads CompoundTag and renders badge icons
    // -------------------------------------------------------------------------
    @Override
    public void appendTooltip(ITooltip tooltip, EntityAccessor accessor, IPluginConfig config) {
        CompoundTag data = accessor.getServerData();

        // Server hasn't populated our keys (vanilla server, or mod not on server)
        if (!data.contains(KEY_SEEN)) return;

        boolean seen   = data.getBoolean(KEY_SEEN);
        boolean caught = data.getBoolean(KEY_CAUGHT);
        boolean shiny  = data.getBoolean(KEY_SHINY);

        if (!seen && !caught) return;

        IElementHelper helper = IElementHelper.get();
        List<IElement> badges = new ArrayList<>();

        if (caught) {
            badges.add(helper.item(getCobblemonItem("poke_ball", Items.EMERALD), 0.75f, "Caught"));
        } else {
            badges.add(helper.item(new ItemStack(Items.SPYGLASS), 0.75f, "Seen"));
        }

        if (shiny && caught) {
            badges.add(helper.item(new ItemStack(Items.NETHER_STAR), 0.75f, "Shiny Caught"));
        }

        if (badges.isEmpty()) return;

        int lines = tooltip.size();

        // Preference 1 — append after "GenderIcon  Name  Lv.XX" (line 0)
        if (lines >= 1) {
            for (IElement e : badges) tooltip.append(0, e);
            return;
        }

        // Preference 2 — append after "♥ XX/XX" (line 1)
        if (lines >= 2) {
            for (IElement e : badges) tooltip.append(1, e);
            return;
        }

        // Preference 3 — insert as new line between HP and Type (after index 1)
        tooltip.add(Math.min(2, lines), badges);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static ItemStack getCobblemonItem(String name, net.minecraft.world.item.Item fallback) {
        try {
            var item = ForgeRegistries.ITEMS.getValue(
                ResourceLocation.fromNamespaceAndPath("cobblemon", name));
            if (item != null && item != Items.AIR) return new ItemStack(item);
        } catch (Exception ignored) {}
        return new ItemStack(fallback);
    }

    /**
     * Reads the private {@code totalDefeatedCounts} field via reflection.
     * Returns 0 on any error — safe fallback.
     */
    private static int getDefeatedCount(PlayerAdvancementData advData, ResourceLocation speciesId) {
        if (!defeatedFieldChecked) {
            defeatedFieldChecked = true;
            try {
                Field f = PlayerAdvancementData.class.getDeclaredField("totalDefeatedCounts");
                f.setAccessible(true);
                defeatedCountsField = f;
            } catch (Exception ignored) {}
        }
        if (defeatedCountsField == null) return 0;
        try {
            @SuppressWarnings("unchecked")
            Map<ResourceLocation, Integer> map =
                (Map<ResourceLocation, Integer>) defeatedCountsField.get(advData);
            return map == null ? 0 : map.getOrDefault(speciesId, 0);
        } catch (Exception ignored) {
            return 0;
        }
    }
}
