package pl.dripeuszek.farm;

// DRIPEUSZEKFARM-V2 (znacznik używany przez workflow do znalezienia projektu)

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CarrotsBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.HoeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;

public class FarmBot {
    /** Przy zbieraniu/sadzeniu podchodzimy blisko (poziomo), żeby od razu podnosić dropy. */
    private static final double CLOSE = 1.3;
    /** Zasięg dla kopania, dirta, skrzyni i trybu bez chodzenia. */
    private static final double REACH = 3.8;
    private static final int SCAN_INTERVAL = 20;
    private static final int Y_RANGE = 4;
    private static final Random RNG = new Random();

    /** Miejsce, o które opieramy stawiany blok (sąsiad dziury) i ściana, w którą klikamy. */
    private record Support(BlockPos nb, Direction side) {}

    // tryby: 0 = zbieranie, 1 = sadzenie, 2 = kopanie (motyka), 3 = uzupełnianie dirta
    @SuppressWarnings("unchecked")
    private static final List<BlockPos>[] lists = new List[]{
            new ArrayList<BlockPos>(), new ArrayList<BlockPos>(), new ArrayList<BlockPos>(), new ArrayList<BlockPos>()};
    private static final Set<BlockPos> blacklist = new HashSet<>();

    private static int scanTimer = 0;
    private static int cooldown = 0;
    private static boolean walking = false;

    private static BlockPos currentTarget = null;
    private static int currentMode = -1;
    private static Support currentSupport = null;
    private static float offX = 0, offZ = 0;
    private static int aimTicks = 0, walkTicks = 0;
    private static BlockPos lastActed = null;
    private static int acts = 0;

    private static int pickupTicks = 0;
    private static long pickupBlockedUntil = 0;

    private static float lastYawErr = 0;
    private static Hand plantHand = Hand.MAIN_HAND;
    private static Boolean savedAutoJump = null;

    // odkładanie do skrzyń
    private static long tickCount = 0;
    private static boolean depositing = false;
    private static BlockPos depChest = null;
    private static final Map<BlockPos, Long> chestBlocked = new HashMap<>();
    private static int depWalkTicks = 0, depAim = 0, openTries = 0, chestFails = 0, lastTotal = -1, chestCd = 0;
    private static boolean selectingChest = false;

    // zaznaczanie stref
    private static Zone selecting = null;
    private static String selectingName = "";
    private static int selStep = 0;

    private static double nearScore;

    public static void reset(MinecraftClient mc) {
        for (List<BlockPos> l : lists) l.clear();
        blacklist.clear();
        chestBlocked.clear();
        scanTimer = 0;
        cooldown = 0;
        currentTarget = null;
        currentMode = -1;
        currentSupport = null;
        aimTicks = 0;
        walkTicks = 0;
        lastActed = null;
        acts = 0;
        pickupTicks = 0;
        pickupBlockedUntil = 0;
        depositing = false;
        depChest = null;
        depWalkTicks = 0;
        depAim = 0;
        openTries = 0;
        chestFails = 0;
        lastTotal = -1;
        chestCd = 0;
        stopWalking(mc);
    }

    // ---------- zaznaczanie ----------

    public static void startSelect(MinecraftClient mc, Zone zone, String name) {
        selecting = zone;
        selectingChest = false;
        selectingName = name;
        selStep = 0;
        mc.setScreen(null);
        msg(mc, "Zaznaczanie (" + name + "): spójrz na blok i wciśnij ENTER – punkt A");
    }

    public static void startSelectChest(MinecraftClient mc) {
        selecting = null;
        selectingChest = true;
        mc.setScreen(null);
        msg(mc, "Skrzynie: patrz na skrzynię + ENTER (ponownie na tej samej = usuń). Klawisz . otwiera menu");
    }

    public static void cancelSelect() {
        selecting = null;
        selectingChest = false;
    }

    public static void confirm(MinecraftClient mc) {
        if ((selecting == null && !selectingChest) || mc.player == null) return;
        HitResult hr = mc.player.raycast(100.0, 0.0f, false);
        if (!(hr instanceof BlockHitResult bhr) || hr.getType() != HitResult.Type.BLOCK) {
            msg(mc, "\u00a7cNie patrzysz na żaden blok");
            return;
        }
        BlockPos pos = bhr.getBlockPos();
        if (selectingChest) { // zostajemy w trybie zaznaczania, żeby dodać kolejne skrzynie
            if (FarmConfig.chests.contains(pos)) {
                FarmConfig.chests.remove(pos);
                msg(mc, "Skrzynia usunięta (zostało: " + FarmConfig.chests.size() + ")");
            } else if (FarmConfig.chests.size() >= FarmConfig.MAX_CHESTS) {
                msg(mc, "\u00a7cMaksymalnie " + FarmConfig.MAX_CHESTS + " skrzyń");
            } else {
                FarmConfig.chests.add(pos);
                msg(mc, "\u00a7aSkrzynia dodana (razem: " + FarmConfig.chests.size() + "). ENTER – kolejna, . – menu");
            }
            FarmConfig.save();
            chestBlocked.clear();
            return;
        }
        if (selStep == 0) {
            selecting.a = pos;
            selecting.b = null;
            selStep = 1;
            msg(mc, "Punkt A ustawiony. Teraz spójrz na przeciwległy róg i wciśnij ENTER – punkt B");
        } else {
            selecting.b = pos;
            selecting = null;
            FarmConfig.save();
            reset(mc);
            mc.setScreen(new FarmScreen());
        }
    }

    private static void msg(MinecraftClient mc, String s) {
        if (mc.player != null) mc.player.sendMessage(Text.literal(s), true);
    }

    // ---------- główna pętla ----------

    public static void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        tickCount++;
        if (!FarmConfig.enabled || p == null || mc.world == null || mc.interactionManager == null) {
            stopWalking(mc);
            restoreAutoJump(mc);
            return;
        }
        applyAutoJump(mc);
        if (mc.currentScreen != null) {
            if (depositing && mc.currentScreen instanceof GenericContainerScreen gcs) handleChest(mc, p, gcs);
            else stopWalking(mc);
            return;
        }
        ClientWorld w = mc.world;

        if (cooldown > 0) cooldown--;
        if (depositing || depositNeeded(p)) {
            if (deposit(mc, p, w)) return;
        }
        if (scanTimer-- <= 0) {
            scan(mc);
            scanTimer = SCAN_INTERVAL;
        }

        boolean haveCarrot = has(p, s -> s.isOf(Items.CARROT)) || p.getOffHandStack().isOf(Items.CARROT);
        boolean haveHoe = has(p, s -> s.getItem() instanceof HoeItem);
        boolean haveDirt = FarmConfig.fillDirt && has(p, s -> s.isOf(Items.DIRT));
        if (FarmConfig.debug && tickCount % 40 == 0) {
            msg(mc, "\u00a77zbierz: " + lists[0].size() + " | sadź: " + lists[1].size() + " | dziury: " + lists[3].size()
                    + " | motyka: " + lists[2].size()
                    + (FarmConfig.fillDirt && !haveDirt ? " \u00a7c| brak dirta w ekwipunku" : ""));
        }

        // brak marchewek do sadzenia -> najpierw zbierz to, co leży na ziemi
        if (!haveCarrot && pickup(mc, p, w)) return;

        Vec3d pos = p.getPos();
        BlockPos best = null;
        int bestMode = -1;

        // wszystkie tryby liczone razem według odległości; sadzenie ma największy priorytet (świeżo zebrana
        // lub naprawiona grządka tuż obok), potem naprawa grządek i dirt, na końcu zbieranie dalszych marchewek
        double bestScore = Double.MAX_VALUE;
        for (int m = 0; m < 4; m++) {
            if (m == 1 && !haveCarrot) continue;
            if (m == 2 && !(haveHoe && FarmConfig.retill)) continue;
            if (m == 3 && !haveDirt) continue;
            double scale = m == 0 ? 1.0 : m == 1 ? 0.25 : 0.5;
            BlockPos c = nearest(m, w, pos, scale);
            if (c != null && nearScore < bestScore) {
                bestScore = nearScore;
                best = c;
                bestMode = m;
            }
        }

        if (best == null) {
            currentTarget = null;
            if (pickup(mc, p, w)) return;
            stopWalking(mc);
            return;
        }

        if (!best.equals(currentTarget) || bestMode != currentMode) {
            currentTarget = best;
            currentMode = bestMode;
            offX = (RNG.nextFloat() - 0.5f) * 0.5f;
            offZ = (RNG.nextFloat() - 0.5f) * 0.5f;
            aimTicks = 0;
            walkTicks = 0;
        }
        if (bestMode == 3) {
            currentSupport = findSupport(best, w);
            if (currentSupport == null) {
                blacklist.add(best);
                currentTarget = null;
                return;
            }
        }

        Vec3d aim = aimPoint(bestMode, best);
        Vec3d eye = p.getEyePos();
        double horiz = Math.hypot(aim.x - p.getX(), aim.z - p.getZ());
        double range = bestMode >= 2 ? REACH : (FarmConfig.walk ? CLOSE : REACH);

        if (horiz > range || eye.distanceTo(aim) > 4.4) {
            if (++walkTicks > 220) { // utknął – olewamy ten cel
                blacklist.add(best);
                currentTarget = null;
                stopWalking(mc);
                return;
            }
            walkTo(mc, p, aim);
            return;
        }

        stopWalking(mc);
        walkTicks = 0;

        // płynne celowanie; akcja dopiero, gdy kamera jest już prawie na celu
        float err = rotateToward(mc, p, aim);
        aimTicks++;
        if (err > 6f && aimTicks < 40) return;
        if (cooldown > 0) return;

        BlockHitResult hit = crosshairHit(mc, best, bestMode);
        if (hit == null) {
            if (aimTicks < 14) return; // jeszcze czekamy, aż celownik trafi w blok
            hit = bestMode == 3
                    ? new BlockHitResult(aim, currentSupport.side(), currentSupport.nb(), false)
                    : new BlockHitResult(aim, Direction.UP, best, false);
        }

        // narzędzia: kilof w głównej ręce do zbierania, marchewki (druga ręka lub slot) do sadzenia,
        // motyka do kopania, dirt do uzupełniania dziur
        if (bestMode == 0) {
            if (!ensurePickaxe(mc, p)) return;
        } else if (bestMode == 1) {
            if (!prepPlant(mc, p)) return;
        } else if (bestMode == 2) {
            if (!selectItem(mc, p, s -> s.getItem() instanceof HoeItem)) return;
        } else {
            if (!selectItem(mc, p, s -> s.isOf(Items.DIRT))) return;
        }

        if (best.equals(lastActed)) acts++;
        else {
            lastActed = best;
            acts = 1;
        }
        if (acts > 8) { // serwer nie przyjmuje akcji – olewamy
            blacklist.add(best);
            acts = 0;
            return;
        }

        switch (bestMode) {
            case 0 -> {
                mc.interactionManager.attackBlock(best, hit.getSide());
                p.swingHand(Hand.MAIN_HAND);
                // grządka pod zebraną marchewką od razu trafia na listę sadzenia
                BlockPos farmland = best.down();
                Zone pz = plantZone();
                if (!pz.isSet() || pz.contains(farmland)) lists[1].add(farmland);
            }
            case 1 -> {
                mc.interactionManager.interactBlock(p, plantHand, hit);
                p.swingHand(plantHand);
            }
            case 2 -> {
                mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit);
                p.swingHand(Hand.MAIN_HAND);
                Zone pz = plantZone();
                if (!pz.isSet() || pz.contains(best)) lists[1].add(best);
            }
            default -> { // 3: postaw dirta w dziurze
                mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit);
                p.swingHand(Hand.MAIN_HAND);
                lists[2].add(best); // świeży dirt od razu robimy grządką
            }
        }
        cooldown = FarmConfig.delay + RNG.nextInt(3);
        if (RNG.nextInt(35) == 0) cooldown += 5 + RNG.nextInt(8); // czasem krótka "chwila zastanowienia"
    }

    private static Zone plantZone() {
        return FarmConfig.plant.isSet() ? FarmConfig.plant : FarmConfig.harvest;
    }

    private static BlockPos nearest(int m, ClientWorld w, Vec3d pos, double scale) {
        BlockPos best = null;
        double bs = Double.MAX_VALUE;
        lists[m].removeIf(bp -> !valid(m, bp, w));
        for (BlockPos bp : lists[m]) {
            if (blacklist.contains(bp)) continue;
            double dx = bp.getX() + 0.5 - pos.x, dz = bp.getZ() + 0.5 - pos.z;
            double h2 = dx * dx + dz * dz;
            if (!FarmConfig.walk && h2 > REACH * REACH) continue;
            double s = h2 * scale;
            if (s < bs) {
                bs = s;
                best = bp;
            }
        }
        nearScore = bs;
        return best;
    }

    /** Podnoszenie wyrzuconych marchewek. Zwraca true, gdy zajęło ten tick. */
    private static boolean pickup(MinecraftClient mc, ClientPlayerEntity p, ClientWorld w) {
        if (tickCount < pickupBlockedUntil) return false;
        List<ItemEntity> items = w.getEntitiesByClass(ItemEntity.class,
                p.getBoundingBox().expand(12, 4, 12), e -> e.getStack().isOf(Items.CARROT));
        if (items.isEmpty()) {
            pickupTicks = 0;
            return false;
        }
        ItemEntity near = null;
        double bd = Double.MAX_VALUE;
        for (ItemEntity e : items) {
            double d = e.squaredDistanceTo(p);
            if (d < bd) {
                bd = d;
                near = e;
            }
        }
        if (++pickupTicks > 150) {
            pickupBlockedUntil = tickCount + 200;
            pickupTicks = 0;
            stopWalking(mc);
            return false;
        }
        double h = Math.hypot(near.getX() - p.getX(), near.getZ() - p.getZ());
        if (h > 0.8) walkTo(mc, p, near.getPos());
        else stopWalking(mc); // stoimy – dropy mają krótkie opóźnienie podniesienia
        return true;
    }

    // ---------- odkładanie do skrzyń ----------

    private static int countCarrots(ClientPlayerEntity p) {
        PlayerInventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isOf(Items.CARROT)) n += s.getCount();
        }
        ItemStack off = p.getOffHandStack();
        if (off.isOf(Items.CARROT)) n += off.getCount();
        return n;
    }

    /** Ile slotów ekwipunku (bez drugiej ręki) zajmują marchewki. */
    private static int carrotSlots(ClientPlayerEntity p) {
        PlayerInventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < 36; i++) {
            if (inv.getStack(i).isOf(Items.CARROT)) n++;
        }
        return n;
    }

    private static boolean hasMovable(ClientPlayerEntity p, int total) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isOf(Items.CARROT) && total - s.getCount() >= FarmConfig.keep) return true;
        }
        return false;
    }

    /** Najbliższa skrzynia, która nie jest chwilowo wyłączona (pełna / nieosiągalna). */
    private static BlockPos pickChest(ClientPlayerEntity p) {
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (BlockPos c : FarmConfig.chests) {
            if (chestBlocked.getOrDefault(c, 0L) > tickCount) continue;
            double d = p.squaredDistanceTo(Vec3d.ofCenter(c));
            if (d < bd) {
                bd = d;
                best = c;
            }
        }
        return best;
    }

    private static boolean depositNeeded(ClientPlayerEntity p) {
        if (FarmConfig.chests.isEmpty() || pickChest(p) == null) return false;
        int total = countCarrots(p);
        if (!hasMovable(p, total)) return false;
        if (carrotSlots(p) >= FarmConfig.depositSlots) return true;
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            if (inv.getStack(i).isEmpty()) return false; // jest wolne miejsce
        }
        return true; // ekwipunek pełny
    }

    /** Idzie do skrzyni i ją otwiera. Zwraca true, gdy zajęło ten tick. */
    private static boolean deposit(MinecraftClient mc, ClientPlayerEntity p, ClientWorld w) {
        if (depChest == null || !FarmConfig.chests.contains(depChest)) {
            depChest = pickChest(p);
            depWalkTicks = 0;
            depAim = 0;
            openTries = 0;
            if (depChest == null) {
                depositing = false;
                return false;
            }
        }
        BlockPos c = depChest;
        depositing = true;
        if (w.getBlockState(c).isAir()) {
            abortDeposit(mc, "\u00a7cW zaznaczonym miejscu nie ma skrzyni");
            return false;
        }
        Vec3d eye = p.getEyePos();
        Vec3d top = Vec3d.of(c).add(0.5, 0.95, 0.5);
        double horiz = Math.hypot(top.x - p.getX(), top.z - p.getZ());
        if (horiz > 2.5 || eye.distanceTo(top) > REACH) {
            if (++depWalkTicks > 400) {
                abortDeposit(mc, "\u00a7cNie mogę dojść do skrzyni – próbuję następną");
                return false;
            }
            walkTo(mc, p, top);
            return true;
        }
        stopWalking(mc);
        depWalkTicks = 0;
        float err = rotateToward(mc, p, top);
        depAim++;
        if (err > 6f && depAim < 40) return true;
        if (cooldown > 0) return true;
        BlockHitResult hit = crosshairHit(mc, c, 0);
        if (hit == null) {
            if (depAim < 14) return true;
            hit = new BlockHitResult(top, Direction.UP, c, false);
        }
        if (++openTries > 6) {
            abortDeposit(mc, "\u00a7cNie mogę otworzyć skrzyni – próbuję następną");
            return false;
        }
        mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit);
        p.swingHand(Hand.MAIN_HAND);
        cooldown = 10 + RNG.nextInt(5);
        return true;
    }

    private static void abortDeposit(MinecraftClient mc, String message) {
        if (depChest != null) chestBlocked.put(depChest, tickCount + 600); // 30 s przerwy dla tej skrzyni
        depChest = null;
        depositing = false;
        openTries = 0;
        depWalkTicks = 0;
        depAim = 0;
        stopWalking(mc);
        msg(mc, message);
    }

    private static void handleChest(MinecraftClient mc, ClientPlayerEntity p, GenericContainerScreen gcs) {
        openTries = 0;
        if (chestCd > 0) {
            chestCd--;
            return;
        }
        GenericContainerScreenHandler h = gcs.getScreenHandler();
        int chestSlots = h.getRows() * 9;
        int total = countCarrots(p);
        if (total == lastTotal) chestFails++;
        else chestFails = 0;
        lastTotal = total;
        if (chestFails >= 6) {
            finishDeposit(mc, p, true);
            return;
        }
        for (int i = chestSlots; i < h.slots.size(); i++) {
            ItemStack s = h.getSlot(i).getStack();
            if (s.isOf(Items.CARROT) && total - s.getCount() >= FarmConfig.keep) {
                mc.interactionManager.clickSlot(h.syncId, i, 0, SlotActionType.QUICK_MOVE, p);
                chestCd = Math.max(1, FarmConfig.delay) + RNG.nextInt(2);
                return;
            }
        }
        finishDeposit(mc, p, false);
    }

    private static void finishDeposit(MinecraftClient mc, ClientPlayerEntity p, boolean chestFull) {
        p.closeHandledScreen();
        if (chestFull && depChest != null) chestBlocked.put(depChest, tickCount + 1200); // pełna: 60 s przerwy
        depChest = null;
        depositing = false;
        chestFails = 0;
        lastTotal = -1;
        chestCd = 0;
        depAim = 0;
        if (chestFull) {
            msg(mc, "\u00a7cSkrzynia pełna – idę do następnej (jeśli jest)");
        } else {
            msg(mc, "\u00a7aMarchewki odłożone do skrzyni");
        }
    }

    // ---------- skanowanie ----------

    private static void scan(MinecraftClient mc) {
        ClientWorld w = mc.world;
        ClientPlayerEntity p = mc.player;
        for (List<BlockPos> l : lists) l.clear();

        BlockPos o = p.getBlockPos();
        int r = FarmConfig.radius;
        long r2 = (long) r * r;

        Zone hz = FarmConfig.harvest;
        Zone pz = plantZone();
        Zone tz = FarmConfig.till;
        boolean fill = FarmConfig.fillDirt;
        Zone fz = tz.isSet() ? tz : (pz.isSet() ? pz : null); // strefa dla dziur (brak = cały zasięg)
        Zone rz = pz.isSet() ? pz : null;                     // strefa naprawy zdeptanych grządek
        boolean retill = FarmConfig.retill;

        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int x = o.getX() - r; x <= o.getX() + r; x++) {
            for (int z = o.getZ() - r; z <= o.getZ() + r; z++) {
                long dx = x - o.getX(), dz = z - o.getZ();
                if (dx * dx + dz * dz > r2) continue;
                if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = o.getY() - Y_RANGE; y <= o.getY() + Y_RANGE; y++) {
                    m.set(x, y, z);
                    BlockState s = w.getBlockState(m);
                    Block b = s.getBlock();
                    if (b instanceof CarrotsBlock c) {
                        if (c.isMature(s) && (!hz.isSet() || hz.contains(m))) lists[0].add(m.toImmutable());
                    } else if (b == Blocks.FARMLAND) {
                        if (w.getBlockState(m.up()).isAir() && (!pz.isSet() || pz.contains(m))) lists[1].add(m.toImmutable());
                    } else if (retill && tz.isSet() && tz.contains(m) && tillable(b, true)) {
                        if (w.getBlockState(m.up()).isAir()) lists[2].add(m.toImmutable());
                    } else if (retill && tillable(b, rz != null) && w.getBlockState(m.up()).isAir()
                            && (rz != null ? rz.contains(m) : floorNeighbors(m, w) >= 2)) {
                        lists[2].add(m.toImmutable()); // zdeptana grządka (dirt w farmie) -> z powrotem motyką
                    } else if (fill && s.isAir() && (fz == null || fz.containsXZ(x, z)) && isHole(m, w)) {
                        lists[3].add(m.toImmutable());
                    }
                }
            }
        }
    }

    /** Dziura w podłożu: powietrze, pod którym nie ma grządki, i jest o co oprzeć stawiany blok. */
    private static boolean isHole(BlockPos pos, ClientWorld w) {
        if (!w.getBlockState(pos).isAir()) return false;
        if (w.getBlockState(pos.down()).isOf(Blocks.FARMLAND)) return false; // to miejsce na roślinę, nie dziura
        Zone tz = FarmConfig.till;
        boolean zoneFloor = tz.isSet() && pos.getY() == tz.floorY() && tz.containsXZ(pos.getX(), pos.getZ());
        // poza najniższą warstwą strefy Kopanie dziurą jest tylko puste miejsce między co najmniej 2 grządkami
        if (!zoneFloor && floorNeighbors(pos, w) < 2) return false;
        return findSupport(pos, w) != null;
    }

    /** Bloki, które motyka zamienia w grządkę (coarse dirt najpierw w dirt, potem w grządkę). */
    private static boolean tillable(Block b, boolean withGrass) {
        return b == Blocks.DIRT || b == Blocks.COARSE_DIRT || b == Blocks.DIRT_PATH || (withGrass && b == Blocks.GRASS_BLOCK);
    }

    /** Ile z 4 sąsiednich bloków (na tej samej wysokości) to grządki. */
    private static int floorNeighbors(BlockPos pos, ClientWorld w) {
        int n = 0;
        for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            if (w.getBlockState(pos.offset(d)).isOf(Blocks.FARMLAND)) n++;
        }
        return n;
    }

    private static Support findSupport(BlockPos pos, ClientWorld w) {
        Direction[] order = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        for (Direction d : order) {
            BlockPos nb = pos.offset(d);
            BlockState s = w.getBlockState(nb);
            if (s.isAir() || !s.getFluidState().isEmpty()) continue;
            if (s.getCollisionShape(w, nb).isEmpty()) continue;
            return new Support(nb, d.getOpposite());
        }
        return null;
    }

    private static boolean valid(int mode, BlockPos pos, ClientWorld w) {
        BlockState s = w.getBlockState(pos);
        return switch (mode) {
            case 0 -> s.getBlock() instanceof CarrotsBlock c && c.isMature(s);
            case 1 -> s.isOf(Blocks.FARMLAND) && w.getBlockState(pos.up()).isAir();
            case 2 -> tillable(s.getBlock(), true) && w.getBlockState(pos.up()).isAir();
            default -> isHole(pos, w);
        };
    }

    /** Punkt celowania z lekkim losowym przesunięciem (inny przy każdym bloku). */
    private static Vec3d aimPoint(int mode, BlockPos pos) {
        if (mode == 3 && currentSupport != null) {
            Direction d = currentSupport.side();
            return Vec3d.ofCenter(currentSupport.nb()).add(d.getOffsetX() * 0.5, d.getOffsetY() * 0.5, d.getOffsetZ() * 0.5);
        }
        double y = mode == 0 ? 0.30 : 0.94;
        return new Vec3d(pos.getX() + 0.5 + offX, pos.getY() + y, pos.getZ() + 0.5 + offZ);
    }

    private static BlockHitResult crosshairHit(MinecraftClient mc, BlockPos pos, int mode) {
        if (mc.crosshairTarget instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK) {
            if (mode == 3) {
                if (currentSupport != null && b.getBlockPos().equals(currentSupport.nb()) && b.getSide() == currentSupport.side()) {
                    return b;
                }
                return null;
            }
            if (b.getBlockPos().equals(pos) && (mode == 0 || b.getSide() == Direction.UP)) return b;
        }
        return null;
    }

    // ---------- kamera i ruch ----------

    /**
     * Płynny, "ludzki" obrót: ułamek pozostałego kąta z losowością, ograniczony prędkością z menu,
     * kwantyzowany do skoku myszy (GCD czułości), przez changeLookDirection jak prawdziwa mysz.
     * Zwraca pozostały błąd w stopniach.
     */
    private static float rotateToward(MinecraftClient mc, ClientPlayerEntity p, Vec3d aim) {
        Vec3d eye = p.getEyePos();
        double dx = aim.x - eye.x, dy = aim.y - eye.y, dz = aim.z - eye.z;
        double h = Math.sqrt(dx * dx + dz * dz);
        float ty = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float tp = MathHelper.clamp((float) -Math.toDegrees(Math.atan2(dy, h)), -90f, 90f);

        double sens = mc.options.getMouseSensitivity().getValue();
        double f = sens * 0.6 + 0.2;
        double g = f * f * f * 8.0;   // jednostka ruchu myszy
        double gcd = g * 0.15;        // stopnie na 1 skok myszy

        float dyaw = MathHelper.wrapDegrees(ty - p.getYaw());
        float dpitch = tp - p.getPitch();
        int cy = counts(dyaw, gcd, FarmConfig.camSpeed);
        int cp = counts(dpitch, gcd, FarmConfig.camSpeed * 0.7f);
        if (cy != 0 || cp != 0) p.changeLookDirection(cy * g, cp * g);

        lastYawErr = Math.abs(MathHelper.wrapDegrees(ty - p.getYaw()));
        return Math.max(lastYawErr, Math.abs(tp - p.getPitch()));
    }

    private static int counts(float d, double gcd, float cap) {
        float ad = Math.abs(d);
        if (ad < gcd * 0.6) return 0;
        float step = ad * (0.16f + RNG.nextFloat() * 0.14f);
        step = Math.max(step, 0.6f);
        step = Math.min(step, cap);
        step = Math.min(step, ad);
        step *= 0.88f + RNG.nextFloat() * 0.24f;
        int c = Math.max(1, Math.round((float) (step / gcd)));
        return d < 0 ? -c : c;
    }

    private static void walkTo(MinecraftClient mc, ClientPlayerEntity p, Vec3d aim) {
        rotateToward(mc, p, aim);
        // idziemy do przodu dopiero, gdy patrzymy mniej więcej w dobrą stronę
        mc.options.forwardKey.setPressed(lastYawErr < 40f);
        // nigdy nie skaczemy (skok na grządkę mógłby ją podeptać)
        walking = true;
    }

    private static void stopWalking(MinecraftClient mc) {
        if (walking && mc != null && mc.options != null) {
            mc.options.forwardKey.setPressed(false);
        }
        walking = false;
    }

    // ---------- narzędzia ----------

    private static int pickScore(ItemStack s) {
        if (s.isEmpty() || !s.isIn(ItemTags.PICKAXES)) return 0;
        String n = s.getName().getString().toLowerCase();
        String want = FarmConfig.pickaxeName == null ? "" : FarmConfig.pickaxeName.toLowerCase();
        return (!want.isEmpty() && n.contains(want)) ? 2 : 1;
    }

    /** Kilof w głównej ręce. Zwraca false na tick, w którym zmieniamy slot (serwer musi się zsynchronizować). */
    private static boolean ensurePickaxe(MinecraftClient mc, ClientPlayerEntity p) {
        if (!FarmConfig.usePickaxe) return true;
        PlayerInventory inv = p.getInventory();
        int best = -1, bestScore = 0;
        for (int i = 0; i < 36; i++) {
            int sc = pickScore(inv.getStack(i));
            if (sc > bestScore) {
                bestScore = sc;
                best = i;
            }
        }
        if (best < 0) return true; // brak kilofa – zbieramy czym się da
        if (pickScore(inv.getStack(inv.selectedSlot)) >= bestScore) return true;
        if (best < 9) {
            inv.selectedSlot = best;
        } else {
            mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, best, inv.selectedSlot, SlotActionType.SWAP, p);
        }
        return false;
    }

    /**
     * Sadzenie: marchewki w drugiej ręce (jeśli jest pusta albo już ma marchewki), inaczej zamiana slotu.
     * Nie ruszamy drugiej ręki, gdy trzyma coś innego (np. totem).
     */
    private static boolean prepPlant(MinecraftClient mc, ClientPlayerEntity p) {
        ItemStack off = p.getOffHandStack();
        if (FarmConfig.offhandPlant && (off.isEmpty() || off.isOf(Items.CARROT))) {
            if (off.isOf(Items.CARROT)) {
                plantHand = Hand.OFF_HAND;
                return true;
            }
            PlayerInventory inv = p.getInventory();
            for (int i = 0; i < 36; i++) {
                if (inv.getStack(i).isOf(Items.CARROT)) {
                    int slot = i < 9 ? 36 + i : i;
                    mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, slot, 40, SlotActionType.SWAP, p);
                    return false;
                }
            }
            return false;
        }
        plantHand = Hand.MAIN_HAND;
        return selectItem(mc, p, s -> s.isOf(Items.CARROT));
    }

    // ---------- auto-skok z ustawień gry ----------

    private static void applyAutoJump(MinecraftClient mc) {
        if (mc.options == null) return;
        if (savedAutoJump == null) savedAutoJump = mc.options.getAutoJump().getValue();
        if (mc.options.getAutoJump().getValue()) mc.options.getAutoJump().setValue(false);
    }

    private static void restoreAutoJump(MinecraftClient mc) {
        if (savedAutoJump != null && mc != null && mc.options != null) {
            mc.options.getAutoJump().setValue(savedAutoJump);
        }
        savedAutoJump = null;
    }

    // ---------- ekwipunek ----------

    private static boolean has(ClientPlayerEntity p, Predicate<ItemStack> pred) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            if (pred.test(inv.getStack(i))) return true;
        }
        return false;
    }

    /** Wybiera przedmiot na pasku; jeśli jest tylko w plecaku, zamienia go na aktualny slot (wtedy zwraca false na ten tick). */
    private static boolean selectItem(MinecraftClient mc, ClientPlayerEntity p, Predicate<ItemStack> pred) {
        PlayerInventory inv = p.getInventory();
        if (pred.test(inv.getStack(inv.selectedSlot))) return true;
        for (int i = 0; i < 9; i++) {
            if (pred.test(inv.getStack(i))) {
                inv.selectedSlot = i;
                return true;
            }
        }
        for (int i = 9; i < 36; i++) {
            if (pred.test(inv.getStack(i))) {
                mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, i, inv.selectedSlot, SlotActionType.SWAP, p);
                return false;
            }
        }
        return false;
    }
}
