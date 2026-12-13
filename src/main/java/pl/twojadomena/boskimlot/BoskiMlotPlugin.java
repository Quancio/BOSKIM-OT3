package pl.twojadomena.boskimlot;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class BoskiMlotPlugin extends JavaPlugin implements Listener, TabCompleter {

    public static final int CUSTOM_MODEL_DATA = 1001;

    private static final double MELEE_DAMAGE = 24.0;
    private static final double THROW_DAMAGE = 19.0;
    private static final double STORM_WRATH_DAMAGE = 22.0;
    private static final double STORM_WRATH_RADIUS = 8.0;
    private static final double HAMMER_SWARM_DAMAGE = 14.0;
    private static final double VORTEX_PULL_RADIUS = 11.0;
    private static final double VORTEX_FINISHER_DAMAGE = 26.0;
    private static final double TARGET_SEARCH_RADIUS = 22.0;

    private static final long THROW_COOLDOWN_MS = 900L;
    private static final long FLIGHT_COOLDOWN_MS = 700L;
    private static final long STORM_COOLDOWN_MS = 2200L;
    private static final long SWARM_COOLDOWN_MS = 3500L;
    private static final long VORTEX_COOLDOWN_MS = 5000L;

    private static final List<Material> POP_BLOCK_MATERIALS = List.of(
            Material.STONE,
            Material.COBBLESTONE,
            Material.DEEPSLATE,
            Material.ANDESITE,
            Material.GRANITE,
            Material.DIORITE,
            Material.OAK_LOG,
            Material.SPRUCE_LOG,
            Material.CALCITE,
            Material.TUFF,
            Material.PACKED_ICE
    );

    private NamespacedKey hammerKey;
    private NamespacedKey attackDamageKey;
    private NamespacedKey attackSpeedKey;

    private final Map<UUID, Long> throwCooldowns = new HashMap<>();
    private final Map<UUID, Long> flightCooldowns = new HashMap<>();
    private final Map<UUID, Long> stormCooldowns = new HashMap<>();
    private final Map<UUID, Long> swarmCooldowns = new HashMap<>();
    private final Map<UUID, Long> vortexCooldowns = new HashMap<>();
    private final Map<UUID, Integer> stormCharge = new HashMap<>();

    private final Map<UUID, BukkitTask> flightTasks = new HashMap<>();
    private final Set<UUID> activeThrowers = new HashSet<>();
    private final Set<UUID> glidingFlyers = new HashSet<>();
    private final List<ActiveThrownHammer> thrownHammers = new ArrayList<>();
    private final List<ItemDisplay> activeItemDisplays = new ArrayList<>();
    private final List<BlockDisplay> activeBlockDisplays = new ArrayList<>();
    private final List<BukkitTask> activeTasks = new ArrayList<>();

    @Override
    public void onEnable() {
        this.hammerKey = new NamespacedKey(this, "boski_mlot_id");
        this.attackDamageKey = new NamespacedKey(this, "boski_mlot_attack_damage");
        this.attackSpeedKey = new NamespacedKey(this, "boski_mlot_attack_speed");

        getServer().getPluginManager().registerEvents(this, this);

        var cmd = getCommand("boskimlot");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }

        startPassiveAndHudTask();
        getLogger().info("BoskiMlot v2.0 uruchomiony!");
    }

    @Override
    public void onDisable() {
        for (BukkitTask task : activeTasks) {
            if (task != null && !task.isCancelled()) {
                task.cancel();
            }
        }
        activeTasks.clear();
        flightTasks.clear();

        Iterator<ActiveThrownHammer> it = thrownHammers.iterator();
        while (it.hasNext()) {
            ActiveThrownHammer hammer = it.next();
            hammer.cleanupAndReturn();
            it.remove();
        }

        for (ItemDisplay id : activeItemDisplays) {
            if (id != null && id.isValid()) {
                id.remove();
            }
        }
        activeItemDisplays.clear();

        for (BlockDisplay bd : activeBlockDisplays) {
            if (bd != null && bd.isValid()) {
                bd.remove();
            }
        }
        activeBlockDisplays.clear();

        for (UUID flyerId : glidingFlyers) {
            Player p = getServer().getPlayer(flyerId);
            if (p != null && p.isOnline()) {
                p.setGliding(false);
            }
        }
        glidingFlyers.clear();
        activeThrowers.clear();
    }

    public ItemStack createBoskiMlot() {
        ItemStack item = new ItemStack(Material.NETHERITE_AXE);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }

        Component displayName = Component.text("⚡ BOSKI MŁOT (MJÖLNIR) ⚡", NamedTextColor.AQUA)
                .decoration(TextDecoration.BOLD, true)
                .decoration(TextDecoration.ITALIC, false);

        List<Component> lore = List.of(
                Component.empty(),
                Component.text("Moce Pasywne (w dłoni):", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Szybkość II, Siła II, Odporność I, Ogniochronność", NamedTextColor.AQUA)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Pełna odporność na upadek + lądowanie z falą uderzeniową", NamedTextColor.AQUA)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("Zdolności Aktywne:", NamedTextColor.GOLD)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Prawy klik: ", NamedTextColor.YELLOW)
                        .append(Component.text("Rzut 3D z łańcuchowym odbiciem (do 3 celów)", NamedTextColor.WHITE))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Shift + Prawy klik: ", NamedTextColor.YELLOW)
                        .append(Component.text("Lot Thora sterowany myszką (Shift+LPM lądowanie)", NamedTextColor.WHITE))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Shift + Lewy klik: ", NamedTextColor.YELLOW)
                        .append(Component.text("Gniew Burzy (fala piorunów w promieniu 8m)", NamedTextColor.WHITE))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Klawisz F: ", NamedTextColor.YELLOW)
                        .append(Component.text("6 wirujących młotów 3D atakujących cel", NamedTextColor.WHITE))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Shift + Klawisz F: ", NamedTextColor.YELLOW)
                        .append(Component.text("Grawitacyjny Wir Błyskawic (przyciąga i miażdży)", NamedTextColor.WHITE))
                        .decoration(TextDecoration.ITALIC, false)
        );

        meta.displayName(displayName);
        meta.lore(lore);
        meta.setUnbreakable(true);
        meta.setEnchantmentGlintOverride(true);

        meta.addItemFlags(
                ItemFlag.HIDE_UNBREAKABLE,
                ItemFlag.HIDE_ATTRIBUTES,
                ItemFlag.HIDE_ENCHANTS
        );

        AttributeModifier damageMod = new AttributeModifier(
                attackDamageKey,
                MELEE_DAMAGE - 1.0,
                AttributeModifier.Operation.ADD_NUMBER,
                EquipmentSlotGroup.HAND
        );
        AttributeModifier speedMod = new AttributeModifier(
                attackSpeedKey,
                -2.0,
                AttributeModifier.Operation.ADD_NUMBER,
                EquipmentSlotGroup.HAND
        );
        meta.addAttributeModifier(Attribute.ATTACK_DAMAGE, damageMod);
        meta.addAttributeModifier(Attribute.ATTACK_SPEED, speedMod);

        meta.getPersistentDataContainer().set(hammerKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);

        item.setData(DataComponentTypes.CUSTOM_MODEL_DATA,
                CustomModelData.customModelData()
                        .addFloat((float) CUSTOM_MODEL_DATA)
                        .build());

        return item;
    }

    public boolean isBoskiMlot(@Nullable ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }
        Byte marker = meta.getPersistentDataContainer().get(hammerKey, PersistentDataType.BYTE);
        return marker != null && marker == (byte) 1;
    }

    private boolean holdsBoskiMlot(Player player) {
        PlayerInventory inv = player.getInventory();
        return isBoskiMlot(inv.getItemInMainHand()) || isBoskiMlot(inv.getItemInOffHand());
    }

    private void addCharge(Player player, int amount) {
        UUID id = player.getUniqueId();
        int next = Math.min(100, stormCharge.getOrDefault(id, 0) + amount);
        stormCharge.put(id, next);
    }

    private void startPassiveAndHudTask() {
        BukkitTask task = new BukkitRunnable() {
            int cycle = 0;

            @Override
            public void run() {
                cycle++;
                for (Player player : getServer().getOnlinePlayers()) {
                    if (!player.isOnline() || player.isDead()) {
                        continue;
                    }
                    if (holdsBoskiMlot(player) || activeThrowers.contains(player.getUniqueId())) {
                        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 1, true, false, true));
                        player.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 60, 1, true, false, true));
                        player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 60, 0, true, false, true));
                        player.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 60, 0, true, false, true));
                        player.setFallDistance(0f);

                        addCharge(player, 2);
                        int charge = stormCharge.getOrDefault(player.getUniqueId(), 0);

                        if (!glidingFlyers.contains(player.getUniqueId()) && cycle % 2 == 0) {
                            renderStormHud(player, charge);
                        }

                        player.getWorld().spawnParticle(
                                Particle.DUST,
                                player.getLocation().add(0, 1.0, 0),
                                4,
                                0.35,
                                0.35,
                                0.35,
                                0.01,
                                new Particle.DustOptions(Color.fromRGB(50, 210, 255), 1.15f)
                        );
                        if (charge >= 100) {
                            player.getWorld().spawnParticle(
                                    Particle.ELECTRIC_SPARK,
                                    player.getLocation().add(0, 1.1, 0),
                                    3,
                                    0.4,
                                    0.5,
                                    0.4,
                                    0.03
                            );
                        }
                    }
                }
            }
        }.runTaskTimer(this, 5L, 5L);
        activeTasks.add(task);
    }

    private void renderStormHud(Player player, int charge) {
        int filledBars = charge / 10;
        StringBuilder bar = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            bar.append(i < filledBars ? "█" : "░");
        }
        NamedTextColor color = (charge >= 100) ? NamedTextColor.GOLD : NamedTextColor.AQUA;
        String suffix = (charge >= 100) ? " [PRZECIĄŻENIE BURZY GOTOWE!]" : "";
        player.sendActionBar(
                Component.text("⚡ Moc Burzy: ", NamedTextColor.GRAY)
                        .append(Component.text(bar.toString(), color))
                        .append(Component.text(" " + charge + "%" + suffix, color))
        );
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL
                && (holdsBoskiMlot(player) || glidingFlyers.contains(player.getUniqueId()))) {
            event.setCancelled(true);
            player.setFallDistance(0f);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGlideToggle(EntityToggleGlideEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (glidingFlyers.contains(player.getUniqueId()) && !event.isGliding()) {
            event.setCancelled(true);
            player.setGliding(true);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onMeleeAttack(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) {
            return;
        }
        ItemStack weapon = player.getInventory().getItemInMainHand();
        if (!isBoskiMlot(weapon)) {
            return;
        }

        Entity target = event.getEntity();
        Location hitLoc = target.getLocation().add(0, 1.0, 0);
        World world = target.getWorld();

        int charge = stormCharge.getOrDefault(player.getUniqueId(), 0);
        boolean overloaded = charge >= 100;
        if (overloaded) {
            stormCharge.put(player.getUniqueId(), 0);
            event.setDamage(event.getDamage() * 1.6);
            player.sendActionBar(Component.text("⚡ KRYTYCZNE UDERZENIE BURZY! ⚡", NamedTextColor.GOLD).decoration(TextDecoration.BOLD, true));
        } else {
            addCharge(player, 20);
        }

        world.strikeLightningEffect(target.getLocation());
        spawnBlueLightningBurst(world, hitLoc, overloaded ? 2.4 : 1.6, overloaded ? 70 : 45);
        spawnPoppingBlocks(target.getLocation(), overloaded ? 14 : 8);
        world.playSound(hitLoc, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.3f, overloaded ? 0.9f : 1.15f);

        Vector knockDir = target.getLocation().toVector()
                .subtract(player.getLocation().toVector())
                .setY(overloaded ? 0.75 : 0.45);
        if (knockDir.lengthSquared() > 0.0001) {
            target.setVelocity(knockDir.normalize().multiply(overloaded ? 1.85 : 1.35));
        }
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        Player player = event.getPlayer();

        ItemStack usedItem = event.getItem();
        if (!isBoskiMlot(usedItem)) {
            if (event.getHand() == EquipmentSlot.HAND) {
                usedItem = player.getInventory().getItemInMainHand();
            } else if (event.getHand() == EquipmentSlot.OFF_HAND) {
                usedItem = player.getInventory().getItemInOffHand();
            }
            if (!isBoskiMlot(usedItem)) {
                return;
            }
        }

        boolean isRightClick = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        boolean isLeftClick = action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK;

        if (isRightClick) {
            event.setCancelled(true);
            if (player.isSneaking()) {
                triggerMouseGuidedFlight(player);
            } else {
                triggerThrowHammer(player, event.getHand(), usedItem);
            }
        } else if (isLeftClick && player.isSneaking()) {
            if (glidingFlyers.contains(player.getUniqueId())) {
                stopFlight(player, true);
                return;
            }
            triggerStormWrath(player);
        }
    }

    @EventHandler
    public void onSwapHandItems(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (isBoskiMlot(event.getMainHandItem()) || isBoskiMlot(event.getOffHandItem())) {
            event.setCancelled(true);
            if (player.isSneaking()) {
                triggerGravityStormVortex(player);
            } else {
                triggerOrbitingHammersAttack(player);
            }
        }
    }

    private void stopFlight(Player player, boolean superheroLanding) {
        UUID uuid = player.getUniqueId();
        boolean wasFlying = glidingFlyers.remove(uuid);
        BukkitTask task = flightTasks.remove(uuid);
        if (task != null && !task.isCancelled()) {
            task.cancel();
        }
        activeTasks.remove(task);

        if (player.isOnline()) {
            player.setGliding(false);
            player.setFallDistance(0f);

            if (wasFlying && superheroLanding) {
                Location loc = player.getLocation();
                World w = player.getWorld();
                w.strikeLightningEffect(loc);
                spawnBlueRing(w, loc.clone().add(0, 0.3, 0), 3.5, 42);
                spawnBlueRing(w, loc.clone().add(0, 0.5, 0), 5.5, 56);
                spawnPoppingBlocks(loc, 12);
                w.playSound(loc, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1.4f, 0.95f);

                for (Entity entity : w.getNearbyEntities(loc, 5.5, 4.0, 5.5)) {
                    if (entity instanceof LivingEntity living && !entity.getUniqueId().equals(uuid)) {
                        living.damage(15.0, player);
                        Vector push = entity.getLocation().toVector().subtract(loc.toVector()).setY(0.6);
                        if (push.lengthSquared() > 0.001) {
                            entity.setVelocity(push.normalize().multiply(1.3));
                        }
                    }
                }
                player.sendActionBar(Component.text("⚡ LĄDOWANIE BOGA PIORUNÓW! ⚡", NamedTextColor.AQUA));
            } else {
                player.sendActionBar(Component.text("Zakończono lot.", NamedTextColor.AQUA));
            }
        }
    }

    private void triggerMouseGuidedFlight(Player player) {
        UUID uuid = player.getUniqueId();
        if (glidingFlyers.contains(uuid)) {
            stopFlight(player, true);
            return;
        }

        long now = System.currentTimeMillis();
        long last = flightCooldowns.getOrDefault(uuid, 0L);
        if (now - last < FLIGHT_COOLDOWN_MS) {
            return;
        }
        flightCooldowns.put(uuid, now);

        player.setFallDistance(0f);
        player.setGliding(true);
        glidingFlyers.add(uuid);

        Vector upwardBoost = player.getLocation().getDirection().normalize().multiply(0.95);
        upwardBoost.setY(Math.max(upwardBoost.getY() + 0.65, 1.05));
        player.setVelocity(upwardBoost);

        World world = player.getWorld();
        world.playSound(player.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1.1f, 1.3f);
        world.playSound(player.getLocation(), Sound.ITEM_TRIDENT_RIPTIDE_3, 1.35f, 1.05f);

        BukkitTask flightTask = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks++;
                if (!player.isOnline() || player.isDead() || !glidingFlyers.contains(uuid) || ticks > 140) {
                    stopFlight(player, false);
                    return;
                }

                player.setFallDistance(0f);
                if (!player.isGliding()) {
                    player.setGliding(true);
                }

                Vector look = player.getLocation().getDirection().normalize();
                double speed = (ticks <= 12) ? 1.25 : 1.05;
                Vector desired = look.multiply(speed);
                if (ticks <= 10) {
                    desired.setY(Math.max(desired.getY(), 0.58));
                } else {
                    desired.setY(desired.getY() * 0.96 + 0.03);
                }

                Vector blended = player.getVelocity().multiply(0.4).add(desired.multiply(0.6));
                player.setVelocity(blended);

                Location loc = player.getLocation().add(0, 0.8, 0);
                World w = player.getWorld();
                Location hammerHandLoc = player.getLocation().add(
                        look.clone().multiply(0.65).add(new Vector(0, 1.35, 0))
                );

                w.spawnParticle(
                        Particle.DUST,
                        hammerHandLoc,
                        6,
                        0.15,
                        0.15,
                        0.15,
                        0.02,
                        new Particle.DustOptions(Color.fromRGB(80, 225, 255), 1.4f)
                );
                w.spawnParticle(Particle.ELECTRIC_SPARK, hammerHandLoc, 5, 0.14, 0.14, 0.14, 0.03);

                spawnBlueRing(w, loc, 1.1, 18);
                w.spawnParticle(Particle.ELECTRIC_SPARK, loc, 8, 0.3, 0.3, 0.3, 0.05);

                if (ticks % 5 == 0) {
                    player.sendActionBar(Component.text("⚡ LOT THORA — Steruj myszką | [Shift + LPM] Uderz w ziemię", NamedTextColor.AQUA));
                }

                if (ticks % 16 == 0) {
                    w.playSound(loc, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.45f, 1.45f);
                }
            }
        }.runTaskTimer(this, 1L, 1L);

        flightTasks.put(uuid, flightTask);
        activeTasks.add(flightTask);
    }

    private void triggerGravityStormVortex(Player owner) {
        UUID ownerId = owner.getUniqueId();
        long now = System.currentTimeMillis();
        long last = vortexCooldowns.getOrDefault(ownerId, 0L);
        if (now - last < VORTEX_COOLDOWN_MS) {
            return;
        }
        vortexCooldowns.put(ownerId, now);

        RayTraceResult targetRay = owner.rayTraceBlocks(18.0, FluidCollisionMode.NEVER);
        Location center = (targetRay != null && targetRay.getHitPosition() != null)
                ? targetRay.getHitPosition().toLocation(owner.getWorld()).add(0, 0.5, 0)
                : owner.getLocation().add(owner.getLocation().getDirection().normalize().multiply(8.0));

        World world = owner.getWorld();
        ItemStack hammerIcon = createBoskiMlot();

        ItemDisplay vortexHammer = world.spawn(center.clone().add(0, 3.2, 0), ItemDisplay.class, id -> {
            id.setItemStack(hammerIcon);
            id.setGlowing(true);
            id.setGlowColorOverride(Color.fromRGB(50, 210, 255));
            id.setInterpolationDuration(1);
            id.setInterpolationDelay(0);
            id.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(0f, 0f, 1f, 0f),
                    new Vector3f(2.2f, 2.2f, 2.2f),
                    new AxisAngle4f(0f, 0f, 1f, 0f)
            ));
        });
        activeItemDisplays.add(vortexHammer);

        world.playSound(center, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1.5f, 0.75f);
        playerMessage(owner, "⚡ GRAWITACYJNY WIR BURZY! ⚡", NamedTextColor.GOLD);

        BukkitTask vortexTask = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks++;
                if (!owner.isOnline() || owner.isDead() || !vortexHammer.isValid()) {
                    if (vortexHammer.isValid()) {
                        vortexHammer.remove();
                    }
                    activeItemDisplays.remove(vortexHammer);
                    activeTasks.remove(this);
                    cancel();
                    return;
                }

                if (ticks <= 45) {
                    double dropY = 3.2 - (ticks * 0.03);
                    vortexHammer.teleport(center.clone().add(0, dropY, 0));
                    vortexHammer.setTransformation(new Transformation(
                            new Vector3f(0f, 0f, 0f),
                            new AxisAngle4f(ticks * 0.55f, 0f, 1f, 0f),
                            new Vector3f(2.2f, 2.2f, 2.2f),
                            new AxisAngle4f((float) Math.PI, 1f, 0f, 0f)
                    ));

                    double ringRadius = VORTEX_PULL_RADIUS * (1.0 - (ticks / 55.0));
                    spawnBlueRing(world, center.clone().add(0, 0.4, 0), Math.max(1.5, ringRadius), 32);
                    world.spawnParticle(Particle.ELECTRIC_SPARK, center.clone().add(0, 1.5, 0), 18, 2.2, 1.5, 2.2, 0.08);

                    for (Entity e : world.getNearbyEntities(center, VORTEX_PULL_RADIUS, 6.0, VORTEX_PULL_RADIUS)) {
                        if (e instanceof LivingEntity living && !e.getUniqueId().equals(ownerId)) {
                            Vector pull = center.toVector().subtract(e.getLocation().toVector());
                            if (pull.lengthSquared() > 0.25) {
                                Vector pullVel = pull.normalize().multiply(0.42).setY(0.14);
                                e.setVelocity(e.getVelocity().multiply(0.5).add(pullVel));
                            }
                            if (ticks % 15 == 0) {
                                living.damage(4.0, owner);
                            }
                        }
                    }
                    if (ticks % 12 == 0) {
                        world.playSound(center, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.8f, 1.4f);
                    }
                    return;
                }

                vortexHammer.remove();
                activeItemDisplays.remove(vortexHammer);

                world.strikeLightningEffect(center);
                spawnBlueLightningBurst(world, center.clone().add(0, 1.0, 0), 3.2, 90);
                spawnPoppingBlocks(center, 16);
                world.playSound(center, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1.8f, 0.8f);
                world.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1.1f);

                for (Entity e : world.getNearbyEntities(center, 6.5, 5.0, 6.5)) {
                    if (e instanceof LivingEntity living && !e.getUniqueId().equals(ownerId)) {
                        living.damage(VORTEX_FINISHER_DAMAGE, owner);
                        Vector launch = e.getLocation().toVector().subtract(center.toVector()).setY(0.95);
                        if (launch.lengthSquared() < 0.01) {
                            launch = new Vector(0, 1.1, 0);
                        }
                        e.setVelocity(launch.normalize().multiply(1.45));
                    }
                }

                activeTasks.remove(this);
                cancel();
            }
        }.runTaskTimer(this, 1L, 1L);
        activeTasks.add(vortexTask);
    }

    private void triggerOrbitingHammersAttack(Player owner) {
        UUID ownerId = owner.getUniqueId();
        long now = System.currentTimeMillis();
        long last = swarmCooldowns.getOrDefault(ownerId, 0L);
        if (now - last < SWARM_COOLDOWN_MS) {
            return;
        }
        swarmCooldowns.put(ownerId, now);

        LivingEntity target = findNearestTarget(owner, TARGET_SEARCH_RADIUS, Collections.emptySet());
        if (target == null) {
            owner.sendActionBar(Component.text("Brak celu w pobliżu!", NamedTextColor.AQUA));
            return;
        }

        World world = owner.getWorld();
        int hammerCount = 6;
        List<ItemDisplay> orbitingDisplays = new ArrayList<>();
        ItemStack hammerIcon = createBoskiMlot();

        for (int i = 0; i < hammerCount; i++) {
            double angle = (2.0 * Math.PI * i) / hammerCount;
            Location spawnLoc = owner.getLocation().add(Math.cos(angle) * 2.2, 1.0, Math.sin(angle) * 2.2);
            ItemDisplay display = world.spawn(spawnLoc, ItemDisplay.class, id -> {
                id.setItemStack(hammerIcon);
                id.setGlowing(true);
                id.setGlowColorOverride(Color.fromRGB(60, 215, 255));
                id.setInterpolationDuration(1);
                id.setInterpolationDelay(0);
                id.setTransformation(new Transformation(
                        new Vector3f(0f, 0f, 0f),
                        new AxisAngle4f(0f, 0f, 1f, 0f),
                        new Vector3f(1.15f, 1.15f, 1.15f),
                        new AxisAngle4f(0f, 0f, 1f, 0f)
                ));
            });
            orbitingDisplays.add(display);
            activeItemDisplays.add(display);
        }

        world.playSound(owner.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1.2f, 1.25f);

        BukkitTask swarmTask = new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks++;
                if (!owner.isOnline() || owner.isDead() || orbitingDisplays.isEmpty() || ticks > 80) {
                    cleanupItemDisplays(orbitingDisplays);
                    activeTasks.remove(this);
                    cancel();
                    return;
                }

                if (ticks <= 22) {
                    double heightOffset = 1.0 + (ticks * 0.14);
                    double radius = 2.2;
                    for (int i = 0; i < orbitingDisplays.size(); i++) {
                        ItemDisplay display = orbitingDisplays.get(i);
                        if (!display.isValid()) {
                            continue;
                        }
                        double angle = (2.0 * Math.PI * i) / orbitingDisplays.size() + (ticks * 0.32);
                        Location nextLoc = owner.getLocation().add(
                                Math.cos(angle) * radius,
                                heightOffset,
                                Math.sin(angle) * radius
                        );
                        display.teleport(nextLoc);
                        display.setTransformation(new Transformation(
                                new Vector3f(0f, 0f, 0f),
                                new AxisAngle4f(ticks * 0.5f, 0f, 1f, 0f),
                                new Vector3f(1.15f, 1.15f, 1.15f),
                                new AxisAngle4f(0.4f, 1f, 0f, 0f)
                        ));
                        world.spawnParticle(Particle.ELECTRIC_SPARK, nextLoc, 2, 0.1, 0.1, 0.1, 0.02);
                    }
                    return;
                }

                LivingEntity currentTarget = (target.isValid() && !target.isDead())
                        ? target
                        : findNearestTarget(owner, TARGET_SEARCH_RADIUS, Collections.emptySet());

                if (currentTarget == null || !currentTarget.isValid() || currentTarget.isDead()) {
                    cleanupItemDisplays(orbitingDisplays);
                    activeTasks.remove(this);
                    cancel();
                    return;
                }

                Location aimLoc = currentTarget.getLocation().add(0, 1.0, 0);
                boolean anyReached = false;

                Iterator<ItemDisplay> iter = orbitingDisplays.iterator();
                while (iter.hasNext()) {
                    ItemDisplay display = iter.next();
                    if (!display.isValid()) {
                        iter.remove();
                        continue;
                    }
                    Vector toTarget = aimLoc.toVector().subtract(display.getLocation().toVector());
                    double dist = toTarget.length();
                    if (dist <= 1.25) {
                        anyReached = true;
                        activeItemDisplays.remove(display);
                        display.remove();
                        iter.remove();
                    } else {
                        Vector step = toTarget.normalize().multiply(1.55);
                        display.teleport(display.getLocation().add(step));
                        display.setTransformation(new Transformation(
                                new Vector3f(0f, 0f, 0f),
                                new AxisAngle4f(ticks * 0.8f, 1f, 0.5f, 0f),
                                new Vector3f(1.15f, 1.15f, 1.15f),
                                new AxisAngle4f(0f, 0f, 1f, 0f)
                        ));
                        world.spawnParticle(
                                Particle.DUST,
                                display.getLocation(),
                                3,
                                0.12,
                                0.12,
                                0.12,
                                0.01,
                                new Particle.DustOptions(Color.fromRGB(60, 210, 255), 1.25f)
                        );
                    }
                }

                if (anyReached) {
                    Location impactLoc = currentTarget.getLocation();
                    world.strikeLightningEffect(impactLoc);
                    currentTarget.damage(HAMMER_SWARM_DAMAGE, owner);
                    addCharge(owner, 10);
                    spawnBlueLightningBurst(world, impactLoc.clone().add(0, 1.0, 0), 1.6, 40);
                    spawnPoppingBlocks(impactLoc, 8);
                    world.playSound(impactLoc, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.2f, 1.15f);
                }

                if (orbitingDisplays.isEmpty()) {
                    activeTasks.remove(this);
                    cancel();
                }
            }
        }.runTaskTimer(this, 1L, 1L);
        activeTasks.add(swarmTask);
    }

    private void cleanupItemDisplays(List<ItemDisplay> displays) {
        for (ItemDisplay display : displays) {
            if (display != null && display.isValid()) {
                display.remove();
            }
            activeItemDisplays.remove(display);
        }
        displays.clear();
    }

    @Nullable
    private LivingEntity findNearestTarget(Player owner, double maxRadius, Set<UUID> excludedIds) {
        return findNearestTargetFromPoint(owner.getLocation(), owner, maxRadius, excludedIds);
    }

    @Nullable
    private LivingEntity findNearestTargetFromPoint(Location origin, Player owner, double maxRadius, Set<UUID> excludedIds) {
        World world = origin.getWorld();
        if (world == null) {
            return null;
        }
        double maxSq = maxRadius * maxRadius;
        LivingEntity best = null;
        double bestDistSq = Double.MAX_VALUE;

        for (Entity entity : world.getNearbyEntities(origin, maxRadius, maxRadius, maxRadius)) {
            if (!(entity instanceof LivingEntity living)) {
                continue;
            }
            if (entity.getUniqueId().equals(owner.getUniqueId()) || excludedIds.contains(entity.getUniqueId())) {
                continue;
            }
            if (!living.isValid() || living.isDead()) {
                continue;
            }
            double dSq = entity.getLocation().distanceSquared(origin);
            if (dSq <= maxSq && dSq < bestDistSq) {
                bestDistSq = dSq;
                best = living;
            }
        }
        return best;
    }

    private void spawnPoppingBlocks(Location center, int count) {
        World world = center.getWorld();
        if (world == null) {
            return;
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();

        for (int i = 0; i < count; i++) {
            Material chosenMat = POP_BLOCK_MATERIALS.get(rng.nextInt(POP_BLOCK_MATERIALS.size()));
            BlockData blockData = chosenMat.createBlockData();

            double angle = (2.0 * Math.PI * i) / count + rng.nextDouble(-0.2, 0.2);
            double spread = 0.55 + rng.nextDouble(0.25, 0.85);
            Location start = center.clone().add(Math.cos(angle) * spread, 0.15, Math.sin(angle) * spread);

            BlockDisplay display = world.spawn(start, BlockDisplay.class, bd -> {
                bd.setBlock(blockData);
                bd.setInterpolationDuration(2);
                bd.setInterpolationDelay(0);
                bd.setTransformation(new Transformation(
                        new Vector3f(-0.2f, -0.2f, -0.2f),
                        new AxisAngle4f(0f, 0f, 1f, 0f),
                        new Vector3f(0.45f, 0.45f, 0.45f),
                        new AxisAngle4f(0f, 0f, 1f, 0f)
                ));
            });
            activeBlockDisplays.add(display);

            Vector vel = new Vector(
                    Math.cos(angle) * (0.22 + rng.nextDouble(0.05, 0.18)),
                    0.52 + rng.nextDouble(0.15, 0.35),
                    Math.sin(angle) * (0.22 + rng.nextDouble(0.05, 0.18))
            );

            BukkitTask popTask = new BukkitRunnable() {
                int t = 0;
                final Vector v = vel.clone();

                @Override
                public void run() {
                    t++;
                    if (!display.isValid() || t > 16) {
                        if (display.isValid()) {
                            display.remove();
                        }
                        activeBlockDisplays.remove(display);
                        activeTasks.remove(this);
                        cancel();
                        return;
                    }
                    v.setY(v.getY() - 0.085);
                    display.teleport(display.getLocation().add(v));
                    display.setTransformation(new Transformation(
                            new Vector3f(-0.2f, -0.2f, -0.2f),
                            new AxisAngle4f(t * 0.45f, 1f, 0.5f, 1f),
                            new Vector3f(0.45f, 0.45f, 0.45f),
                            new AxisAngle4f(0f, 0f, 1f, 0f)
                    ));
                }
            }.runTaskTimer(this, 1L, 1L);
            activeTasks.add(popTask);
        }
    }

    private void triggerThrowHammer(Player player, @Nullable EquipmentSlot hand, ItemStack originalStack) {
        UUID playerId = player.getUniqueId();
        if (activeThrowers.contains(playerId)) {
            player.sendActionBar(Component.text("Młot jest już w locie!", NamedTextColor.AQUA));
            return;
        }

        long now = System.currentTimeMillis();
        long last = throwCooldowns.getOrDefault(playerId, 0L);
        if (now - last < THROW_COOLDOWN_MS) {
            return;
        }
        throwCooldowns.put(playerId, now);

        ItemStack thrownCopy = originalStack.clone();
        thrownCopy.setAmount(1);

        EquipmentSlot targetSlot = (hand == EquipmentSlot.OFF_HAND) ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
        if (targetSlot == EquipmentSlot.HAND && isBoskiMlot(player.getInventory().getItemInMainHand())) {
            player.getInventory().setItemInMainHand(null);
        } else if (targetSlot == EquipmentSlot.OFF_HAND && isBoskiMlot(player.getInventory().getItemInOffHand())) {
            player.getInventory().setItemInOffHand(null);
        } else {
            removeSingleHammerFromInventory(player);
        }

        Location startLoc = player.getEyeLocation().add(player.getLocation().getDirection().normalize().multiply(0.9));
        World world = player.getWorld();

        ItemDisplay display = world.spawn(startLoc, ItemDisplay.class, id -> {
            id.setItemStack(thrownCopy);
            id.setGlowing(true);
            id.setGlowColorOverride(Color.fromRGB(60, 220, 255));
            id.setBillboard(Display.Billboard.FIXED);
            id.setInterpolationDuration(1);
            id.setInterpolationDelay(0);
            id.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(0f, 0f, 1f, 0f),
                    new Vector3f(1.35f, 1.35f, 1.35f),
                    new AxisAngle4f(0f, 0f, 1f, 0f)
            ));
        });
        activeItemDisplays.add(display);

        activeThrowers.add(playerId);
        world.playSound(startLoc, Sound.ITEM_TRIDENT_THROW, 1.35f, 0.9f);
        world.playSound(startLoc, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.7f, 1.4f);

        ActiveThrownHammer activeHammer = new ActiveThrownHammer(player, display, thrownCopy, targetSlot);
        thrownHammers.add(activeHammer);
        activeHammer.start();
    }

    private void triggerStormWrath(Player player) {
        long now = System.currentTimeMillis();
        long last = stormCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - last < STORM_COOLDOWN_MS) {
            return;
        }
        stormCooldowns.put(player.getUniqueId(), now);

        Location center = player.getLocation();
        World world = player.getWorld();

        world.playSound(center, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1.6f, 0.85f);
        spawnPoppingBlocks(center, 14);

        for (double r = 1.5; r <= STORM_WRATH_RADIUS; r += 1.6) {
            spawnBlueRing(world, center.clone().add(0, 0.4, 0), r, (int) (r * 14));
        }
        spawnBlueLightningBurst(world, center.clone().add(0, 1.0, 0), 2.8, 70);

        List<LivingEntity> victims = new ArrayList<>();
        for (Entity entity : world.getNearbyEntities(center, STORM_WRATH_RADIUS, STORM_WRATH_RADIUS, STORM_WRATH_RADIUS)) {
            if (!(entity instanceof LivingEntity living)) {
                continue;
            }
            if (entity.getUniqueId().equals(player.getUniqueId())) {
                continue;
            }
            if (entity.getLocation().distanceSquared(center) <= STORM_WRATH_RADIUS * STORM_WRATH_RADIUS) {
                victims.add(living);
            }
        }

        int chainIndex = 0;
        for (LivingEntity victim : victims) {
            long delayTicks = Math.min(chainIndex * 2L, 12L);
            chainIndex++;

            BukkitTask strikeTask = new BukkitRunnable() {
                @Override
                public void run() {
                    activeTasks.remove(this);
                    if (!victim.isValid() || victim.isDead()) {
                        return;
                    }
                    Location vLoc = victim.getLocation();
                    victim.getWorld().strikeLightningEffect(vLoc);
                    victim.damage(STORM_WRATH_DAMAGE, player);
                    addCharge(player, 15);

                    Vector push = vLoc.toVector()
                            .subtract(center.toVector())
                            .setY(0.7);
                    if (push.lengthSquared() > 0.0001) {
                        victim.setVelocity(push.normalize().multiply(1.25));
                    }
                    spawnBlueLightningBurst(victim.getWorld(), vLoc.clone().add(0, 1.0, 0), 1.4, 32);
                    spawnPoppingBlocks(vLoc, 6);
                    victim.getWorld().playSound(vLoc, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.0f, 1.25f);
                }
            }.runTaskLater(this, delayTicks);
            activeTasks.add(strikeTask);
        }
    }

    private void spawnBlueRing(World world, Location center, double radius, int points) {
        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(40, 200, 255), 1.35f);
        for (int i = 0; i < points; i++) {
            double angle = (2.0 * Math.PI * i) / points;
            double x = Math.cos(angle) * radius;
            double z = Math.sin(angle) * radius;
            Location pointLoc = center.clone().add(x, 0, z);
            world.spawnParticle(Particle.DUST, pointLoc, 1, 0, 0, 0, 0, dust);
            if (i % 3 == 0) {
                world.spawnParticle(Particle.ELECTRIC_SPARK, pointLoc, 1, 0.03, 0.03, 0.03, 0.02);
            }
        }
    }

    private void spawnBlueLightningBurst(World world, Location loc, double radius, int count) {
        Particle.DustOptions brightCyan = new Particle.DustOptions(Color.fromRGB(95, 230, 255), 1.55f);
        Particle.DustOptions deepBlue = new Particle.DustOptions(Color.fromRGB(20, 125, 255), 1.35f);

        world.spawnParticle(Particle.DUST, loc, count / 2, radius * 0.4, radius * 0.4, radius * 0.4, 0.05, brightCyan);
        world.spawnParticle(Particle.DUST, loc, count / 2, radius * 0.4, radius * 0.4, radius * 0.4, 0.05, deepBlue);
        world.spawnParticle(Particle.ELECTRIC_SPARK, loc, count / 2, radius * 0.35, radius * 0.35, radius * 0.35, 0.12);
        world.spawnParticle(Particle.SOUL_FIRE_FLAME, loc, Math.max(8, count / 4), radius * 0.3, radius * 0.3, radius * 0.3, 0.05);

        spawnBlueRing(world, loc, radius * 0.75, 24);
    }

    private void playerMessage(Player player, String msg, NamedTextColor color) {
        player.sendActionBar(Component.text(msg, color).decoration(TextDecoration.BOLD, true));
    }

    private void removeSingleHammerFromInventory(Player player) {
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack slotItem = inv.getItem(i);
            if (isBoskiMlot(slotItem)) {
                inv.setItem(i, null);
                return;
            }
        }
    }

    private void returnHammerToPlayer(Player player, ItemStack hammerStack, EquipmentSlot preferredSlot) {
        if (!player.isOnline() || player.isDead()) {
            player.getWorld().dropItemNaturally(player.getLocation(), hammerStack);
            return;
        }

        PlayerInventory inv = player.getInventory();
        if (preferredSlot == EquipmentSlot.OFF_HAND) {
            ItemStack off = inv.getItemInOffHand();
            if (off.getType().isAir()) {
                inv.setItemInOffHand(hammerStack);
                player.playSound(player.getLocation(), Sound.ITEM_TRIDENT_RETURN, 1.25f, 1.15f);
                return;
            }
        } else {
            ItemStack main = inv.getItemInMainHand();
            if (main.getType().isAir()) {
                inv.setItemInMainHand(hammerStack);
                player.playSound(player.getLocation(), Sound.ITEM_TRIDENT_RETURN, 1.25f, 1.15f);
                return;
            }
        }

        Map<Integer, ItemStack> leftover = inv.addItem(hammerStack);
        if (!leftover.isEmpty()) {
            for (ItemStack drop : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), drop);
            }
        }
        player.playSound(player.getLocation(), Sound.ITEM_TRIDENT_RETURN, 1.25f, 1.15f);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        throwCooldowns.remove(uuid);
        flightCooldowns.remove(uuid);
        stormCooldowns.remove(uuid);
        swarmCooldowns.remove(uuid);
        vortexCooldowns.remove(uuid);
        stormCharge.remove(uuid);
        stopFlight(event.getPlayer(), false);

        Iterator<ActiveThrownHammer> it = thrownHammers.iterator();
        while (it.hasNext()) {
            ActiveThrownHammer hammer = it.next();
            if (hammer.ownerId.equals(uuid)) {
                hammer.cleanupAndReturn();
                it.remove();
            }
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!command.getName().equalsIgnoreCase("boskimlot")) {
            return false;
        }

        if (!sender.hasPermission("boskimlot.use")) {
            sender.sendMessage(Component.text("Nie masz uprawnień do tej komendy.", NamedTextColor.RED));
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("moc") && sender instanceof Player p) {
            stormCharge.put(p.getUniqueId(), 100);
            p.playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1.0f, 1.5f);
            p.sendMessage(Component.text("⚡ Moc Burzy naładowana do 100%!", NamedTextColor.GOLD));
            return true;
        }

        Player target;
        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Component.text("Użycie: /boskimlot <gracz|moc>", NamedTextColor.YELLOW));
                return true;
            }
            target = player;
        } else {
            target = getServer().getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage(Component.text("Nie znaleziono gracza online: " + args[0], NamedTextColor.RED));
                return true;
            }
        }

        ItemStack hammer = createBoskiMlot();
        Map<Integer, ItemStack> leftover = target.getInventory().addItem(hammer);
        if (!leftover.isEmpty()) {
            for (ItemStack item : leftover.values()) {
                target.getWorld().dropItemNaturally(target.getLocation(), item);
            }
        }

        target.sendMessage(Component.text("Otrzymałeś ", NamedTextColor.GRAY)
                .append(Component.text("⚡ BOSKI MŁOT (MJÖLNIR) ⚡", NamedTextColor.AQUA).decoration(TextDecoration.BOLD, true))
                .append(Component.text("!", NamedTextColor.GRAY)));

        if (!sender.equals(target)) {
            sender.sendMessage(Component.text("Wręczono BOSKI MŁOT graczowi " + target.getName() + ".", NamedTextColor.GREEN));
        }
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                                @NotNull String alias, @NotNull String[] args) {
        if (!command.getName().equalsIgnoreCase("boskimlot")) {
            return Collections.emptyList();
        }
        if (args.length == 1) {
            String prefix = args[0].toLowerCase();
            List<String> options = new ArrayList<>();
            if ("moc".startsWith(prefix)) {
                options.add("moc");
            }
            for (Player p : getServer().getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(prefix)) {
                    options.add(p.getName());
                }
            }
            return options;
        }
        return Collections.emptyList();
    }

    private final class ActiveThrownHammer {
        private final UUID ownerId;
        private final ItemDisplay display;
        private final ItemStack stack;
        private final EquipmentSlot preferredSlot;
        private final Set<UUID> hitEntities = new HashSet<>();
        private Vector flightDirection;

        private boolean returning = false;
        private boolean finished = false;
        private int bouncesLeft = 2;
        private int ticks = 0;
        private BukkitTask task;

        private ActiveThrownHammer(Player owner, ItemDisplay display, ItemStack stack, EquipmentSlot preferredSlot) {
            this.ownerId = owner.getUniqueId();
            this.display = display;
            this.stack = stack;
            this.preferredSlot = preferredSlot;
            this.flightDirection = owner.getLocation().getDirection().normalize();
        }

        private void start() {
            this.task = new BukkitRunnable() {
                @Override
                public void run() {
                    tick();
                }
            }.runTaskTimer(BoskiMlotPlugin.this, 1L, 1L);
            activeTasks.add(this.task);
        }

        private void tick() {
            if (finished) {
                return;
            }
            ticks++;

            Player owner = getServer().getPlayer(ownerId);
            if (owner == null || !owner.isOnline() || owner.isDead() || !display.isValid()) {
                cleanupAndReturn();
                return;
            }

            if (ticks > 140) {
                cleanupAndReturn();
                return;
            }

            Location current = display.getLocation();
            World world = current.getWorld();
            if (world == null || !current.getWorld().equals(owner.getWorld())) {
                cleanupAndReturn();
                return;
            }

            if (!returning) {
                LivingEntity homingTarget = findNearestTargetFromPoint(current, owner, TARGET_SEARCH_RADIUS, hitEntities);
                Vector dir;
                if (homingTarget != null) {
                    Location targetAim = homingTarget.getLocation().add(0, 1.0, 0);
                    Vector toTarget = targetAim.toVector().subtract(current.toVector());
                    if (toTarget.lengthSquared() > 0.0001) {
                        dir = flightDirection.clone().multiply(0.25).add(toTarget.normalize().multiply(0.75)).normalize();
                        flightDirection = dir.clone();
                    } else {
                        dir = flightDirection.clone();
                    }
                } else {
                    dir = flightDirection.clone();
                }

                double speed = 1.45;
                Vector step = dir.clone().multiply(speed);
                RayTraceResult blockHit = world.rayTraceBlocks(
                        current,
                        dir,
                        speed + 0.35,
                        FluidCollisionMode.NEVER,
                        true
                );

                boolean hitEntity = false;
                for (Entity entity : world.getNearbyEntities(display.getLocation().clone().add(step), 1.65, 1.65, 1.65)) {
                    if (!(entity instanceof LivingEntity living)) {
                        continue;
                    }
                    if (entity.getUniqueId().equals(ownerId)) {
                        continue;
                    }
                    if (hitEntities.add(entity.getUniqueId())) {
                        hitEntity = true;
                        Location eLoc = entity.getLocation();
                        world.strikeLightningEffect(eLoc);
                        living.damage(THROW_DAMAGE, owner);
                        addCharge(owner, 15);
                        spawnBlueLightningBurst(world, eLoc.clone().add(0, 1.0, 0), 1.6, 42);
                        spawnPoppingBlocks(eLoc, 8);
                        world.playSound(eLoc, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.25f, 1.25f);
                        break;
                    }
                }

                if (hitEntity) {
                    LivingEntity nextBounceTarget = findNearestTargetFromPoint(current, owner, 14.0, hitEntities);
                    if (bouncesLeft > 0 && nextBounceTarget != null) {
                        bouncesLeft--;
                        Vector bounceDir = nextBounceTarget.getLocation().add(0, 1.0, 0).toVector().subtract(current.toVector());
                        if (bounceDir.lengthSquared() > 0.001) {
                            flightDirection = bounceDir.normalize();
                        }
                    } else {
                        returning = true;
                    }
                } else if (blockHit != null && blockHit.getHitPosition() != null && homingTarget == null) {
                    Location hitPos = blockHit.getHitPosition().toLocation(world);
                    world.strikeLightningEffect(hitPos);
                    spawnBlueLightningBurst(world, hitPos, 1.5, 35);
                    spawnPoppingBlocks(hitPos, 7);
                    world.playSound(hitPos, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.1f, 1.2f);
                    returning = true;
                } else {
                    display.teleport(current.add(step));
                    if (ticks >= 32) {
                        returning = true;
                    }
                }
            } else {
                Location targetLoc = owner.getEyeLocation().add(0, -0.25, 0);
                Vector toOwner = targetLoc.toVector().subtract(display.getLocation().toVector());
                double dist = toOwner.length();

                if (dist <= 1.65) {
                    cleanupAndReturn();
                    return;
                }

                Vector move = toOwner.normalize().multiply(1.65);
                display.teleport(display.getLocation().add(move));
            }

            display.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(ticks * 0.75f, 1f, 0.25f, 0f),
                    new Vector3f(1.35f, 1.35f, 1.35f),
                    new AxisAngle4f(0f, 0f, 1f, 0f)
            ));

            Location fxLoc = display.getLocation();
            world.spawnParticle(Particle.ELECTRIC_SPARK, fxLoc, 6, 0.18, 0.18, 0.18, 0.04);
            world.spawnParticle(
                    Particle.DUST,
                    fxLoc,
                    6,
                    0.15,
                    0.15,
                    0.15,
                    0.02,
                    new Particle.DustOptions(Color.fromRGB(60, 215, 255), 1.25f)
            );
        }

        private void cleanupAndReturn() {
            if (finished) {
                return;
            }
            finished = true;

            if (task != null && !task.isCancelled()) {
                task.cancel();
            }
            activeTasks.remove(task);
            thrownHammers.remove(this);
            activeThrowers.remove(ownerId);

            if (display.isValid()) {
                display.remove();
            }
            activeItemDisplays.remove(display);

            Player owner = getServer().getPlayer(ownerId);
            if (owner != null && owner.isOnline() && !owner.isDead()) {
                returnHammerToPlayer(owner, stack, preferredSlot);
            } else if (owner != null && owner.getWorld() != null) {
                owner.getWorld().dropItemNaturally(owner.getLocation(), stack);
            }
        }
    }
}
