package io.github.luc1fer1o.passivemobspawn;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.DifficultyInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Fabric 26.2 port of Passive Mob Spawn.
 *
 * The original mod's core rules are intentionally retained:
 * - only daytime, and no dimensions with a ceiling;
 * - check interval defaults to 60 seconds;
 * - search radius 48 blocks;
 * - spawn position at least 16 blocks from the player;
 * - 20 passive animals maximum in the broad player area;
 * - at most 2 animals of the selected type in a 16-block local radius;
 * - up to 96 candidate attempts per check;
 * - weighted entity list in config.
 */
public final class PassiveMobSpawnFabric implements ModInitializer {
    public static final String MOD_ID = "passivemobspawn";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final int SEARCH_RADIUS = 48;
    private static final int POSITION_ATTEMPTS = 96;
    private static final double MIN_PLAYER_DISTANCE = 16.0D;
    private static final int LOCAL_PASSIVE_CAP = 20;
    private static final int SAME_TYPE_RADIUS = 16;
    private static final int SAME_TYPE_CAP = 2;
    private static final int TICKS_PER_SECOND = 20;

    private static final List<String> DEFAULT_MOBS = List.of(
            "minecraft:cow=100",
            "minecraft:sheep=100",
            "minecraft:pig=100",
            "minecraft:chicken=100",
            "minecraft:rabbit=100"
    );

    private static volatile int spawnCheckDelaySeconds = 60;
    private static volatile boolean debug = false;
    private static volatile List<String> configuredMobs = DEFAULT_MOBS;

    @Override
    public void onInitialize() {
        loadConfig();
        ServerTickEvents.END_SERVER_TICK.register(PassiveMobSpawnFabric::onServerTick);
        LOGGER.info("[PassiveMobSpawn] Fabric 26.2 initialized. Check interval: {} seconds.",
                spawnCheckDelaySeconds);
    }

    private static void onServerTick(MinecraftServer server) {
        int interval = Math.max(1, spawnCheckDelaySeconds) * TICKS_PER_SECOND;
        if (server.getTickCount() % interval != 0) {
            return;
        }

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerLevel level = player.level();

            debug("Running spawn check for player {} in {}",
                    player.getGameProfile().name(), level.dimension().identifier());

            if (!level.isBrightOutside()) {
                debug("Skipping player {}: level is not daytime.",
                        player.getGameProfile().name());
                continue;
            }

            if (level.dimensionType().hasCeiling()) {
                debug("Skipping player {}: dimension has a ceiling.",
                        player.getGameProfile().name());
                continue;
            }

            if (hasEnoughPassiveMobsNearPlayer(level, player)) {
                debug("Skipping player {}: local passive mob cap reached.",
                        player.getGameProfile().name());
                continue;
            }

            trySpawnNearPlayer(level, player, level.getRandom());
        }
    }

    private static boolean hasEnoughPassiveMobsNearPlayer(ServerLevel level, ServerPlayer player) {
        AABB area = AABB.ofSize(
                player.position(),
                128.0D,
                level.getHeight(),
                128.0D
        );

        int count = level.getEntitiesOfClass(Animal.class, area).size();
        debug("Found {} passive mobs within broad cap area around player {}. Cap is {}.",
                count, player.getGameProfile().name(), LOCAL_PASSIVE_CAP);
        return count >= LOCAL_PASSIVE_CAP;
    }

    private static void trySpawnNearPlayer(ServerLevel level, ServerPlayer player, RandomSource random) {
        BlockPos playerPos = player.blockPosition();
        CandidateScan scan = findSpawnCandidatesNearPlayer(level, player);

        debug("Scanned {} loaded columns within {} blocks of player {} at {}. Found {} valid grass spawn positions; {} were too close to the player.",
                scan.loadedColumns(), SEARCH_RADIUS, player.getGameProfile().name(),
                formatPos(playerPos), scan.positions().size(), scan.tooClosePositions());

        if (scan.positions().isEmpty()) {
            debug("No passive mob spawned: no valid grass spawn positions found at least {} blocks from player {}.",
                    MIN_PLAYER_DISTANCE, player.getGameProfile().name());
            return;
        }

        List<BlockPos> candidates = new ArrayList<>(scan.positions());
        int attempts = Math.min(POSITION_ATTEMPTS, candidates.size());

        for (int attempt = 0; attempt < attempts; attempt++) {
            BlockPos spawnPos = candidates.remove(random.nextInt(candidates.size()));
            EntityType<?> type = getRandomConfiguredPassiveMob(random);

            if (type == null) {
                debug("Attempt {} skipped at {}: config has no valid passive mobs.",
                        attempt + 1, formatPos(spawnPos));
                continue;
            }

            Identifier entityId = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            debug("Attempt {} selected {} at spawn {}.",
                    attempt + 1, entityId, formatPos(spawnPos));

            if (hasTooManySameMobsNearby(level, type, spawnPos)) {
                debug("Attempt {} denied for {} at {}: same-type local cap reached.",
                        attempt + 1, entityId, formatPos(spawnPos));
                continue;
            }

            SpawnResult result = spawnPassive(level, type, spawnPos, random);
            if (result == SpawnResult.SUCCESS) {
                debug("Attempt {} spawned {} at {}.",
                        attempt + 1, entityId, formatPos(spawnPos));
                return;
            }

            debug("Attempt {} denied for {} at {}: {}.",
                    attempt + 1, entityId, formatPos(spawnPos), result.message);
        }

        debug("No passive mob spawned after trying {} valid candidates near player {}.",
                attempts, player.getGameProfile().name());
    }

    private static CandidateScan findSpawnCandidatesNearPlayer(ServerLevel level, ServerPlayer player) {
        BlockPos playerPos = player.blockPosition();
        List<BlockPos> positions = new ArrayList<>();
        int loadedColumns = 0;
        int tooClose = 0;

        for (int x = playerPos.getX() - SEARCH_RADIUS; x <= playerPos.getX() + SEARCH_RADIUS; x++) {
            for (int z = playerPos.getZ() - SEARCH_RADIUS; z <= playerPos.getZ() + SEARCH_RADIUS; z++) {
                BlockPos columnAtPlayerHeight = new BlockPos(x, playerPos.getY(), z);
                if (!level.hasChunkAt(columnAtPlayerHeight)) {
                    continue;
                }

                loadedColumns++;
                tooClose += addGrassSpawnPositionsInColumn(level, player, x, z, positions);
            }
        }

        return new CandidateScan(positions, loadedColumns, tooClose);
    }

    private static int addGrassSpawnPositionsInColumn(
            ServerLevel level,
            ServerPlayer player,
            int x,
            int z,
            List<BlockPos> positions
    ) {
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(x, maxY, z);
        int tooClose = 0;

        for (int y = maxY; y >= minY; y--) {
            cursor.setY(y);

            if (!level.getBlockState(cursor).is(Blocks.GRASS_BLOCK)) {
                continue;
            }

            BlockState above = level.getBlockState(cursor.above());
            if (!canPassiveMobStandIn(above)) {
                continue;
            }

            BlockPos spawnPos = cursor.above().immutable();
            double distanceSquared = player.distanceToSqr(
                    spawnPos.getX() + 0.5D,
                    spawnPos.getY(),
                    spawnPos.getZ() + 0.5D
            );

            if (distanceSquared < MIN_PLAYER_DISTANCE * MIN_PLAYER_DISTANCE) {
                tooClose++;
            } else {
                positions.add(spawnPos);
            }
        }

        return tooClose;
    }

    private static boolean canPassiveMobStandIn(BlockState state) {
        return state.isAir()
                || state.is(Blocks.SHORT_GRASS)
                || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.FERN)
                || state.is(BlockTags.FLOWERS);
    }

    private static EntityType<?> getRandomConfiguredPassiveMob(RandomSource random) {
        List<WeightedPassiveMob> validEntries = new ArrayList<>();
        int totalWeight = 0;

        for (String rawEntry : configuredMobs) {
            WeightedMobEntry entry = parseWeightedEntry(rawEntry);
            if (entry == null) {
                debug("Ignoring passiveMobs entry '{}': blank or invalid weight format.", rawEntry);
                continue;
            }

            Identifier id = Identifier.tryParse(entry.entityId());
            if (id == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(id)) {
                debug("Ignoring passiveMobs entry '{}': invalid or unknown entity id.", rawEntry);
                continue;
            }

            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(id);
            if (type == EntityTypes.PLAYER) {
                debug("Ignoring passiveMobs entry '{}': player entity is not allowed.", rawEntry);
                continue;
            }

            validEntries.add(new WeightedPassiveMob(type, entry.weight()));
            totalWeight += entry.weight();
        }

        if (validEntries.isEmpty() || totalWeight <= 0) {
            debug("No valid configured passive mob entries found in passiveMobs={}.", configuredMobs);
            return null;
        }

        int selected = random.nextInt(totalWeight);
        for (WeightedPassiveMob entry : validEntries) {
            selected -= entry.weight();
            if (selected < 0) {
                return entry.type();
            }
        }

        return null;
    }

    private static WeightedMobEntry parseWeightedEntry(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }

        String value = raw.trim();
        int equals = value.lastIndexOf('=');
        if (equals < 0) {
            return new WeightedMobEntry(value, 1);
        }

        String entityId = value.substring(0, equals).trim();
        String weightText = value.substring(equals + 1).trim();
        if (entityId.isEmpty()) {
            return null;
        }

        try {
            int weight = Integer.parseInt(weightText);
            return weight > 0 ? new WeightedMobEntry(entityId, weight) : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static boolean hasTooManySameMobsNearby(
            ServerLevel level,
            EntityType<?> type,
            BlockPos spawnPos
    ) {
        AABB area = AABB.ofSize(
                new Vec3(spawnPos.getX() + 0.5D, spawnPos.getY() + 0.5D, spawnPos.getZ() + 0.5D),
                SAME_TYPE_RADIUS * 2.0D,
                SAME_TYPE_RADIUS * 2.0D,
                SAME_TYPE_RADIUS * 2.0D);

        int count = level.getEntitiesOfClass(
                Animal.class,
                area,
                animal -> animal.getType() == type
        ).size();

        debug("Found {} {} mobs within {} blocks of {}. Cap is {}.",
                count, BuiltInRegistries.ENTITY_TYPE.getKey(type),
                SAME_TYPE_RADIUS, formatPos(spawnPos), SAME_TYPE_CAP);
        return count >= SAME_TYPE_CAP;
    }

    private static SpawnResult spawnPassive(
            ServerLevel level,
            EntityType<?> type,
            BlockPos spawnPos,
            RandomSource random
    ) {
        Entity entity = type.create(level, EntitySpawnReason.NATURAL);
        if (entity == null) {
            return SpawnResult.CREATE_FAILED;
        }

        if (!(entity instanceof Animal animal)) {
            return SpawnResult.NOT_AN_ANIMAL;
        }

        animal.snapTo(
                spawnPos.getX() + 0.5D,
                spawnPos.getY(),
                spawnPos.getZ() + 0.5D,
                random.nextFloat() * 360.0F,
                0.0F
        );

        if (!animal.checkSpawnRules(level, EntitySpawnReason.NATURAL)) {
            return SpawnResult.SPAWN_RULES_FAILED;
        }

        if (!animal.checkSpawnObstruction(level)) {
            return SpawnResult.SPAWN_OBSTRUCTION_FAILED;
        }

        if (!level.noCollision(animal)) {
            return SpawnResult.COLLISION_FAILED;
        }

        DifficultyInstance difficulty = level.getCurrentDifficultyAt(spawnPos);
        SpawnGroupData groupData = animal.finalizeSpawn(
                level, difficulty, EntitySpawnReason.NATURAL, null
        );

        level.addFreshEntityWithPassengers(animal);
        return SpawnResult.SUCCESS;
    }

    private static void loadConfig() {
        Path configPath = FabricLoader.getInstance().getConfigDir()
                .resolve("passivemobspawn.properties");

        Properties properties = new Properties();
        if (Files.notExists(configPath)) {
            properties.setProperty("debug", "false");
            properties.setProperty("spawnCheckDelaySeconds", "60");
            properties.setProperty("passiveMobs", String.join(", ", DEFAULT_MOBS));
            try {
                Files.createDirectories(configPath.getParent());
                try (OutputStream output = Files.newOutputStream(configPath)) {
                    properties.store(output,
                            "Passive Mob Spawn - Fabric 26.2 configuration. Mob format: namespace:id=weight");
                }
                LOGGER.info("[PassiveMobSpawn] Created config at {}", configPath);
            } catch (IOException exception) {
                LOGGER.error("[PassiveMobSpawn] Could not create config file.", exception);
            }
        }

        try (InputStream input = Files.newInputStream(configPath)) {
            properties.load(input);
            debug = Boolean.parseBoolean(properties.getProperty("debug", "false").trim());
            spawnCheckDelaySeconds = parseInt(
                    properties.getProperty("spawnCheckDelaySeconds"), 60, 1, 86400
            );

            String mobList = properties.getProperty("passiveMobs", String.join(", ", DEFAULT_MOBS));
            List<String> entries = new ArrayList<>();
            for (String entry : mobList.split(",")) {
                if (!entry.isBlank()) {
                    entries.add(entry.trim());
                }
            }
            configuredMobs = entries.isEmpty() ? DEFAULT_MOBS : List.copyOf(entries);
        } catch (IOException exception) {
            LOGGER.error("[PassiveMobSpawn] Could not read config file; using defaults.", exception);
            configuredMobs = DEFAULT_MOBS;
            spawnCheckDelaySeconds = 60;
            debug = false;
        }
    }

    private static int parseInt(String value, int fallback, int min, int max) {
        try {
            int parsed = Integer.parseInt(value.trim());
            return Math.max(min, Math.min(max, parsed));
        } catch (RuntimeException exception) {
            return fallback;
        }
    }

    private static void debug(String message, Object... arguments) {
        if (debug) {
            LOGGER.info("[PassiveMobSpawn] " + message, arguments);
        }
    }

    private static String formatPos(BlockPos pos) {
        return "(" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
    }

    private record CandidateScan(List<BlockPos> positions, int loadedColumns, int tooClosePositions) {}

    private record WeightedMobEntry(String entityId, int weight) {}

    private record WeightedPassiveMob(EntityType<?> type, int weight) {}

    private enum SpawnResult {
        SUCCESS("success"),
        CREATE_FAILED("entity creation failed"),
        NOT_AN_ANIMAL("configured entity is not an animal"),
        SPAWN_RULES_FAILED("spawn rules failed"),
        SPAWN_OBSTRUCTION_FAILED("spawn obstruction check failed"),
        COLLISION_FAILED("collision check failed");

        private final String message;

        SpawnResult(String message) {
            this.message = message;
        }
    }
}
