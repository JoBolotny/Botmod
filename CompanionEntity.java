package com.example.companionbot.entity;

import com.example.companionbot.CompanionBotMod;
import com.example.companionbot.ai.Mover;
import com.example.companionbot.config.BotConfig;
import com.example.companionbot.memory.BotMemory;
import com.example.companionbot.survival.Survival;
import com.example.companionbot.task.FollowTask;
import com.example.companionbot.task.GuardTask;
import com.example.companionbot.task.TaskManager;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.ai.goal.SwimGoal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.ItemScatterer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;

import java.util.UUID;

/**
 * Бот-компаньон. Обычная сущность (не фейк-игрок): серверная логика целиком в mobTick().
 * Модули: TaskManager (очередь задач), Mover (передвижение), BotActions (действия в мире),
 * BotMemory (память), Survival (выживание и безопасность), собственный инвентарь на 36 слотов.
 */
public class CompanionEntity extends PathAwareEntity {
    /** Держит чанки вокруг бота загруженными, чтобы он не «замирал» далеко от игрока. */
    public static final ChunkTicketType<ChunkPos> CHUNK_TICKET =
            ChunkTicketType.create("companionbot", (a, b) -> Long.compare(a.toLong(), b.toLong()), 80);

    private final SimpleInventory inventory = new SimpleInventory(36);
    private final TaskManager tasks = new TaskManager(this);
    private final Mover mover = new Mover(this);
    private final BotActions actions = new BotActions(this);
    private final BotMemory memory = new BotMemory();
    private final Survival survival = new Survival(this);

    private UUID ownerUuid;
    private String ownerName = "";
    private BlockPos home;
    private String savedMode = "";
    private String lastSaid = "";
    private long lastSaidTick = -1000;

    public CompanionEntity(EntityType<? extends CompanionEntity> type, World world) {
        super(type, world);
        this.setPersistent();
        this.experiencePoints = 0;
        for (EquipmentSlot slot : EquipmentSlot.values()) this.setEquipmentDropChance(slot, 2.0f);
    }

    public static DefaultAttributeContainer.Builder createCompanionAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 30.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.27)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 2.0)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 48.0);
    }

    @Override
    protected void initGoals() {
        this.goalSelector.add(0, new SwimGoal(this));
    }

    // ------------------------------------------------------------------ модули

    public SimpleInventory getInventory() { return inventory; }

    public TaskManager tasks() { return tasks; }

    public Mover mover() { return mover; }

    public BotActions actions() { return actions; }

    public BotMemory memory() { return memory; }

    public Survival survival() { return survival; }

    public boolean isEating() { return survival.isEating(); }

    // ------------------------------------------------------------------ владелец / имя

    public UUID getOwnerUuid() { return ownerUuid; }

    public String getOwnerName() { return ownerName; }

    public void setOwner(PlayerEntity p) {
        this.ownerUuid = p.getUuid();
        this.ownerName = p.getGameProfile().getName();
    }

    public ServerPlayerEntity getOwner() {
        MinecraftServer server = getServer();
        if (server == null || ownerUuid == null) return null;
        return server.getPlayerManager().getPlayer(ownerUuid);
    }

    public boolean isOwnedBy(PlayerEntity p) {
        if (ownerUuid != null && ownerUuid.equals(p.getUuid())) return true;
        String cfg = BotConfig.get().ownerName;
        return ownerUuid == null && !cfg.isEmpty() && cfg.equalsIgnoreCase(p.getGameProfile().getName());
    }

    public String getBotName() {
        return hasCustomName() ? getCustomName().getString() : BotConfig.get().botName;
    }

    public void applyConfigName() {
        this.setCustomName(Text.literal(BotConfig.get().botName));
        this.setCustomNameVisible(true);
    }

    public BlockPos getHome() { return home != null ? home : getBlockPos(); }

    public void setHome(BlockPos p) { this.home = p; }

    public void setSavedMode(String mode) { this.savedMode = mode == null ? "" : mode; }

    // ------------------------------------------------------------------ чат

    public void say(String msg) { say(Text.literal(msg)); }

    public void say(Text msg) {
        if (!(getWorld() instanceof ServerWorld sw)) return;
        long now = sw.getTime();
        String key = msg.getString();
        if (key.equals(lastSaid) && now - lastSaidTick < 100) return;
        lastSaid = key;
        lastSaidTick = now;
        Text full = Text.literal("<" + getBotName() + "> ").formatted(Formatting.AQUA)
                .append(msg.copy().formatted(Formatting.WHITE));
        MinecraftServer server = sw.getServer();
        if (BotConfig.get().broadcastChat) {
            server.getPlayerManager().broadcast(full, false);
        } else {
            ServerPlayerEntity owner = getOwner();
            if (owner != null) owner.sendMessage(full, false);
        }
    }

    // ------------------------------------------------------------------ тик

    @Override
    protected void mobTick() {
        super.mobTick();
        if (getWorld().isClient) return;
        safe("чанки", this::keepChunksLoaded);
        safe("выживание", survival::tick);
        safe("подбор предметов", this::pickupItems);
        safe("память", () -> memory.tick(this));
        actions.tickCooldown();
        safe("задачи", tasks::tick);
        safe("движение", mover::tick);
    }

    private int errorCooldown;

    /** Ошибка в одном модуле не должна ронять сервер: логируем (не чаще раза в 10 с) и продолжаем. */
    private void safe(String module, Runnable r) {
        try {
            r.run();
        } catch (Exception e) {
            if (errorCooldown-- <= 0) {
                errorCooldown = 200;
                CompanionBotMod.LOGGER.error("Companion Bot: ошибка в модуле «" + module + "»", e);
            }
        }
    }

    private void keepChunksLoaded() {
        if (age % 40 != 0 || !(getWorld() instanceof ServerWorld sw)) return;
        ChunkPos cp = new ChunkPos(getBlockPos());
        sw.getChunkManager().addTicket(CHUNK_TICKET, cp, BotConfig.get().chunkLoadRadius, cp);
    }

    private void pickupItems() {
        if (age % 4 != 0) return;
        Box box = getBoundingBox().expand(1.6, 0.8, 1.6);
        for (ItemEntity ie : getWorld().getEntitiesByClass(ItemEntity.class, box,
                e -> e.isAlive() && !e.cannotPickup() && !e.getCommandTags().contains("companion_gift"))) {
            ItemStack stack = ie.getStack();
            if (stack.isEmpty()) continue;
            int before = stack.getCount();
            ItemStack rest = inventory.addStack(stack.copy());
            int taken = before - rest.getCount();
            if (taken <= 0) continue;
            sendPickup(ie, taken);
            if (rest.isEmpty()) ie.discard(); else ie.setStack(rest);
        }
    }

    /** Вызывается при загрузке в мир (ENTITY_LOAD): восстановить постоянный приказ. */
    public void onLoadedIntoWorld() {
        if (getWorld().isClient) return;
        if (home == null) home = getBlockPos();
        if (!hasCustomName()) applyConfigName();
        claimOwner();
        if ("FOLLOW".equals(savedMode)) tasks.setStanding(new FollowTask(this, null));
        else if ("GUARD".equals(savedMode)) tasks.setStanding(new GuardTask(this));
    }

    /** Бот, призванный яйцом, выбирает владельца: игрока из конфига либо ближайшего. */
    private void claimOwner() {
        if (ownerUuid != null) return;
        MinecraftServer server = getServer();
        if (server == null) return;
        String cfg = BotConfig.get().ownerName;
        PlayerEntity p = cfg.isEmpty() ? null : server.getPlayerManager().getPlayer(cfg);
        if (p == null) p = getWorld().getClosestPlayer(this, 24);
        if (p == null) return;
        setOwner(p);
        say("Привет, " + ownerName + "! Я бот-компаньон. Напиши «помощь», чтобы узнать, что я умею.");
    }

    /** Отпустить бота: вещи выпадают на землю, сущность исчезает. */
    public void dismiss() {
        dropInventory();
        discard();
    }

    // ------------------------------------------------------------------ урон, смерть, броня

    @Override
    protected void damageArmor(DamageSource source, float amount) {
        if (amount <= 0f) return;
        int dmg = Math.max(1, (int) (amount / 4f));
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack s = getEquippedStack(slot);
            if (!s.isEmpty() && s.getItem() instanceof ArmorItem) s.damage(dmg, this, e -> { });
        }
    }

    @Override
    public void onDeath(DamageSource source) {
        super.onDeath(source);
        if (getWorld().isClient) return;
        ServerPlayerEntity owner = getOwner();
        if (owner != null) {
            owner.sendMessage(Text.literal("<" + getBotName() + "> ✖ Я погиб в точке "
                    + getBlockPos().getX() + " " + getBlockPos().getY() + " " + getBlockPos().getZ()
                    + ". Мои вещи выпали там. Призови нового: /bot spawn").formatted(Formatting.RED), false);
        }
    }

    @Override
    protected void dropInventory() {
        super.dropInventory();
        ItemScatterer.spawn(getWorld(), getBlockPos(), inventory);
        inventory.clear();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack s = getEquippedStack(slot);
            if (!s.isEmpty()) {
                dropStack(s);
                equipStack(slot, ItemStack.EMPTY);
            }
        }
    }

    // ------------------------------------------------------------------ взаимодействие

    @Override
    public ActionResult interactMob(PlayerEntity player, Hand hand) {
        if (getWorld().isClient) return ActionResult.SUCCESS;
        if (!(player instanceof ServerPlayerEntity sp)) return ActionResult.PASS;
        if (!isOwnedBy(sp)) {
            sp.sendMessage(Text.literal("<" + getBotName() + "> Я слушаюсь только своего владельца.")
                    .formatted(Formatting.GRAY), false);
            return ActionResult.CONSUME;
        }
        if (ownerUuid == null) setOwner(sp);
        if (sp.isSneaking()) {
            sp.openHandledScreen(new SimpleNamedScreenHandlerFactory(
                    (syncId, playerInv, p) -> GenericContainerScreenHandler.createGeneric9x4(syncId, playerInv, inventory),
                    Text.literal(getBotName() + ": инвентарь")));
        } else {
            sp.sendMessage(Text.literal("<" + getBotName() + "> " + survival.statusLine()), false);
        }
        return ActionResult.CONSUME;
    }

    // ------------------------------------------------------------------ сохранение

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.put("BotInventory", inventory.toNbtList());
        if (ownerUuid != null) nbt.putUuid("BotOwner", ownerUuid);
        nbt.putString("BotOwnerName", ownerName);
        if (home != null) nbt.putLong("BotHome", home.asLong());
        nbt.put("BotMemory", memory.toNbt());
        nbt.putFloat("BotFood", survival.food());
        String mode = "";
        if (tasks.standing() instanceof GuardTask) mode = "GUARD";
        else if (tasks.standing() instanceof FollowTask) mode = "FOLLOW";
        nbt.putString("BotMode", mode);
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        if (nbt.contains("BotInventory", NbtElement.LIST_TYPE)) {
            inventory.readNbtList(nbt.getList("BotInventory", NbtElement.COMPOUND_TYPE));
        }
        if (nbt.containsUuid("BotOwner")) ownerUuid = nbt.getUuid("BotOwner");
        ownerName = nbt.getString("BotOwnerName");
        if (nbt.contains("BotHome")) home = BlockPos.fromLong(nbt.getLong("BotHome"));
        if (nbt.contains("BotMemory", NbtElement.COMPOUND_TYPE)) memory.fromNbt(nbt.getCompound("BotMemory"));
        if (nbt.contains("BotFood")) survival.setFood(nbt.getFloat("BotFood"));
        savedMode = nbt.getString("BotMode");
    }
}
