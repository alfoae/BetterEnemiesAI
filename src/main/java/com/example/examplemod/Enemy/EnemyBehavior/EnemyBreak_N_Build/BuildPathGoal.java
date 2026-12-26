package com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build;

import com.example.examplemod.Enemy.EnemyBehavior.EnemyPursuit_N_Search.PursuitBehavior.PursuitEnemyBehavior;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.Run_N_JumpUtils;
import com.example.examplemod.debug.BuildDebug;
import com.example.examplemod.debug.BuildGoalDebug;
import com.example.examplemod.debug.DebugLog;
import com.example.examplemod.debug.MobDebug;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * навігація заблокована, але причина НЕ суцільна стіна (це {@link DigThroughWallsGoal}), а
 * відсутність опори під ногами. Спільний гейт і "куди йдемо" — {@link EnemyBreak_N_BuildUtils}.
 * <p>
 * Два режими, обирається щотіку заново залежно від різниці висот з ціллю:
 * <ul>
 *   <li><b>Climb</b> (ціль значно вище — {@link EnemyBreak_N_BuildUtils#CLIMB_HEIGHT_THRESHOLD}) —
 *       ставить блок під ноги і стрибає, "піларить" вгору. Якщо щось заважає стрибку (стеля над
 *       головою) — спочатку ламає його ({@link EnemyBreak_N_BuildUtils#isBreakable}/{@link EnemyBreak_N_BuildUtils#breakBlock}),
 *       саме як просив користувач: "якщо перекриває блок — ламає". ТІЛЬКИ під час
 *       GOING_TO_LAST_SEEN/SEARCHING чи для не-гравця — живе переслідування гравця тепер
 *       веде {@link TowerClimbGoal}.</li>
 *   <li><b>Bridge</b> (ціль приблизно на тій самій висоті, але попереду яма) — кладе блок під
 *       наступний горизонтальний крок, щоб з'явилась опора, і йде далі.</li>
 * </ul>
 * Розмежування з {@link DigThroughWallsGoal} природне через {@code canUse()}: якщо наступний
 * крок — суцільний блок (стіна), тут {@code canUse()} поверне false (це не яма і не підйом),
 * і копання само візьме на себе. Явної координації між двома Goal-ами не потрібно.
 */
public class BuildPathGoal extends Goal implements BuildGoalDebug {

    private static final int RETARGET_INTERVAL_TICKS = 40;
    private static final int STUCK_CHECK_INTERVAL_TICKS = 20;
    private static final double ARRIVED_DIST_SQ = 4.0;
    // v21: ця ціль тепер тікає КОЖЕН ігровий тік (requiresUpdateEveryTick). Раніше ваніль викликала tick() раз на 2 тіки, тож "10"
    // насправді означало 20 тіків. Темп підйому/ламання лишаю тим самим реальним (20 ігрових тіків); міст ставить блоки не за
    // цим кулдауном, а за затримкою placeBlock (bridgePlaceDelayMin/MaxTicks, 4-5 тіків).
    private static final int BUILD_ACTION_COOLDOWN_TICKS = 20; // не ставити/ламати щотіку - виглядає природніше

    private final Mob mob;

    private BlockPos buildTarget;
    private int retargetTimer;
    private int stuckCheckTimer;
    private int actionCooldown;

    // v30 DEBUG: поля лише для дебаг-логу, на логіку цілі НЕ впливають.
    private String dbgWhy = "";          // причина останнього результату canUse()
    private String dbgStopWhy = "";      // причина останнього canContinueToUse()==false
    private int dbgStopTick = -1;        // tickCount моба, коли canContinueToUse() востаннє повернув false

    public BuildPathGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK, Goal.Flag.JUMP));
    }

    // v21: щотіку. Без цього ваніль викликає tick() цілі лише раз на 2 тіки (Mob#serverAiStep) - затримка між блоками мосту
    // 4-5 тіків була б неможлива (виходять лише парні), а підлога під ногами у польоті пропускала б вікно.
    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        boolean result = canUseInner();
        if (BuildDebug.on()) {
            BuildDebug.goalCanUse(this.mob, "BuildPathGoal", result, this.dbgWhy);
        }
        return result;
    }

    // v30: колишнє тіло canUse() без змін логіки; додано лише запис причини (dbgWhy) для дебаг-логу.
    private boolean canUseInner() {
        if (!EnemyBreak_N_BuildUtils.canOperate(this.mob)) {
            this.dbgWhy = "canOperate=false";
            return false;
        }
        if (!(this.mob.level() instanceof ServerLevel level)) {
            this.dbgWhy = "світ не серверний";
            return false;
        }
        Vec3 chasePos = PursuitEnemyBehavior.getChasePosition(this.mob);
        if (chasePos == null) {
            this.dbgWhy = "chasePos=null";
            return false;
        }
        if (!EnemyBreak_N_BuildUtils.isPathBlocked(this.mob, chasePos)) {
            this.dbgWhy = "isPathBlocked=false";
            return false;
        }

        BlockPos target = EnemyBreak_N_BuildUtils.findNearestOpenArea(this.mob, level, chasePos);
        boolean climb = needsClimb(target);

        // Підйом до ЖИВОЇ позиції гравця тепер веде TowerClimbGoal (проекція/зона/стіни) - тут
        // навмисно віддаємо йому чергу (чистий stop()/start(), а не бійка за прапорці по
        // пріоритету). GOING_TO_LAST_SEEN/SEARCHING лишаються тут: "як можна швидше, ігноруючи
        // всю логіку зони" - саме так, як просив користувач.
        if (climb && PursuitEnemyBehavior.isLiveChasing(this.mob)) {
            if (BuildDebug.on()) {
                this.dbgWhy = "needsClimb=true і гравець ЖИВИЙ (CHASING) -> підйом віддано TowerClimbGoal (пріоритет 2) | ціль_площі=" + BuildDebug.p(target);
            }
            return false;
        }

        boolean bridge = !climb && needsBridge(level, target);
        // ТИМЧАСОВИЙ DEBUG: canUse() перевіряється щотіку, поки Goal НЕ активний - throttle
        // через tickCount, інакше зафлудить чат поки шлях постійно "заблокований", але Goal
        // з якоїсь причини не стартує (canUse true, але щось конфліктує по прапорцях).
        if (this.mob.tickCount % 20 == 0) {
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG BuildPathGoal] canUse(): target=" + target
                    + " needsClimb=" + climb + " needsBridge=" + bridge
                    + " -> canUse=" + (climb || bridge));
        }
        if (BuildDebug.on()) {
            this.dbgWhy = "isPathBlocked=true ціль_площі=" + BuildDebug.p(target) + " needsClimb=" + climb + " needsBridge=" + bridge
                    + " (підйом ТУТ лише для GOING_TO_LAST_SEEN; міст - коли під наступним кроком нема isSolid())";
        }
        return climb || bridge;
    }

    @Override
    public boolean canContinueToUse() {
        boolean result = canContinueInner();
        if (!result) {
            this.dbgStopTick = this.mob.tickCount;
        }
        return result;
    }

    // v30: колишнє тіло canContinueToUse() без змін логіки; додано лише запис причини зупинки (dbgStopWhy).
    private boolean canContinueInner() {
        if (!EnemyBreak_N_BuildUtils.canOperate(this.mob)) {
            this.dbgStopWhy = "canOperate=false (терраформінг вимкнено / mobGriefing=false / не переслідує / SEARCHING)";
            return false;
        }
        if (this.buildTarget == null) {
            this.dbgStopWhy = "buildTarget=null (скинуто в tick(): шлях розблоковано, моб дійшов або chasePos=null)";
            return false;
        }
        // Те саме правило, що й у canUse(): якщо мобу знадобився підйом і при цьому вже жива
        // (не GTLS/SEARCHING) ціль - це тепер територія TowerClimbGoal, віддаємо чергу чистим
        // stop()-ом, а не тягнемо на собі до кінця підйому.
        boolean stay = !needsClimb(this.buildTarget) || !PursuitEnemyBehavior.isLiveChasing(this.mob);
        if (!stay) {
            this.dbgStopWhy = "підйом до ЖИВОГО гравця -> віддаю чергу TowerClimbGoal | buildTarget=" + this.buildTarget;
        }
        return stay;
    }

    @Override
    public void start() {
        this.retargetTimer = 0;
        this.stuckCheckTimer = STUCK_CHECK_INTERVAL_TICKS;
        this.actionCooldown = 0;
        // ТИМЧАСОВИЙ DEBUG
        EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG BuildPathGoal] START моб=" + this.mob.blockPosition());
        this.dbgStopWhy = "";
        this.dbgStopTick = -1;
        if (BuildDebug.on()) {
            BuildDebug.goalStart(this.mob, "BuildPathGoal", () -> "чому_canUse=" + this.dbgWhy + " | " + BuildDebug.mobBrief(this.mob));
        }
    }

    @Override
    public void stop() {
        // ТИМЧАСОВИЙ DEBUG: лог ДО обнулення buildTarget, інакше в повідомленні буде null.
        if (BuildDebug.on()) {
            BuildDebug.goalStop(this.mob, "BuildPathGoal", debugStopWhy(), () -> "buildTarget=" + BuildDebug.p(this.buildTarget) + " | "
                    + BuildDebug.mobBrief(this.mob));
        }
        EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG BuildPathGoal] STOP. Був target=" + this.buildTarget
                + " моб=" + this.mob.blockPosition());
        this.buildTarget = null;
        this.mob.getNavigation().stop();
        if (this.mob.level() instanceof ServerLevel level) {
            EnemyBreak_N_BuildUtils.cancelMining(level, this.mob);
        }
    }

    @Override
    public void tick() {
        // Цей Goal активний лише поки canOperate()==true (живе переслідування) — моб має бігти,
        // поки прокладає шлях/піларить до гравця.
        Run_N_JumpUtils.applyDefaultRun(this.mob);

        if (!(this.mob.level() instanceof ServerLevel level)) return;

        // v19: блок, відкладений через власний хітбокс моба, повторюємо щотіку, поки моб підстрибнув (див. placeBlock).
        EnemyBreak_N_BuildUtils.retryPendingPlacement(level, this.mob);

        Vec3 chasePos = PursuitEnemyBehavior.getChasePosition(this.mob);
        if (chasePos == null) {
            if (BuildDebug.on()) {
                BuildDebug.event(DebugLog.Cat.BUILD, this.mob, "СКИДАННЯ(chasePos=null)", () -> "buildTarget=" + BuildDebug.p(this.buildTarget)
                        + " -> null; ціль зупиниться на наступній перевірці canContinueToUse");
            }
            this.buildTarget = null;
            return;
        }

        if (--this.retargetTimer <= 0 || this.buildTarget == null) {
            BlockPos oldTarget = this.buildTarget; // ТИМЧАСОВИЙ DEBUG
            this.buildTarget = EnemyBreak_N_BuildUtils.findNearestOpenArea(this.mob, level, chasePos);
            this.retargetTimer = RETARGET_INTERVAL_TICKS;
            if (BuildDebug.on()) {
                final BlockPos dbgOld = oldTarget;
                BuildDebug.change(DebugLog.Cat.BUILD, this.mob, "retarget", String.valueOf(this.buildTarget.asLong()), RETARGET_INTERVAL_TICKS, () ->
                        "РЕТАРГЕТ buildTarget " + BuildDebug.p(dbgOld) + " -> " + BuildDebug.p(this.buildTarget) + " (findNearestOpenArea від chasePos="
                                + BuildDebug.v(chasePos) + ", інтервал " + RETARGET_INTERVAL_TICKS + "т) | ноги=" + BuildDebug.p(EnemyBreak_N_BuildUtils.feetCell(this.mob))
                                + " Δy(ціль-ноги)=" + (this.buildTarget.getY() - EnemyBreak_N_BuildUtils.feetCell(this.mob).getY()));
            }
            // ТИМЧАСОВИЙ DEBUG: показує СТАРУ і НОВУ ціль поруч - якщо вони сильно "стрибають"
            // між ретаргетами (замість поступового наближення), це і є ефект "то туди, то назад".
            if (oldTarget != null && !oldTarget.equals(this.buildTarget)) {
                EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG BuildPathGoal] RETARGET "
                        + oldTarget + " -> " + this.buildTarget);
            }
        }

        if (--this.stuckCheckTimer <= 0) {
            this.stuckCheckTimer = STUCK_CHECK_INTERVAL_TICKS;
            if (!EnemyBreak_N_BuildUtils.isPathBlocked(this.mob, chasePos)) {
                // ТИМЧАСОВИЙ DEBUG
                EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG BuildPathGoal] СКИДАННЯ (stuckCheck): "
                        + "шлях більше не заблокований. target=" + this.buildTarget);
                if (BuildDebug.on()) {
                    BuildDebug.event(DebugLog.Cat.BUILD, this.mob, "СКИДАННЯ(stuckCheck)", () -> "isPathBlocked=false: шлях більше не заблокований (будівництво вдалось або "
                            + "з'явився обхід/паркур) | buildTarget=" + BuildDebug.p(this.buildTarget) + " | " + EnemyBreak_N_BuildUtils.debugTrackers(this.mob));
                }
                this.buildTarget = null;
                return;
            }
        }

        if (EnemyBreak_N_BuildUtils.feetCell(this.mob).distSqr(this.buildTarget) <= ARRIVED_DIST_SQ
                && !EnemyBreak_N_BuildUtils.isPathBlocked(this.mob, chasePos)) {
            // ТИМЧАСОВИЙ DEBUG: якщо ЦЕ спрацьовує майже одразу після старту - схоже на кейс
            // "добіг до найближчої точки, миттєво вирішив що прийшов, і все скинулось".
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG BuildPathGoal] СКИДАННЯ (arrived): "
                    + "моб=" + this.mob.blockPosition() + " target=" + this.buildTarget);
            if (BuildDebug.on()) {
                BuildDebug.event(DebugLog.Cat.BUILD, this.mob, "СКИДАННЯ(arrived)", () -> "ноги=" + BuildDebug.p(EnemyBreak_N_BuildUtils.feetCell(this.mob))
                        + " у межах " + ARRIVED_DIST_SQ + " (відстань²) від buildTarget=" + BuildDebug.p(this.buildTarget) + " і шлях більше не заблокований");
            }
            this.buildTarget = null;
            return;
        }

        // ТИМЧАСОВИЙ DEBUG: heartbeat раз/сек поки Goal активний.
        if (this.mob.tickCount % 20 == 0) {
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, String.format(
                    "[DEBUG BuildPathGoal] активний. моб=%s target=%s chasePos=(%.1f,%.1f,%.1f) climb=%s onGround=%s",
                    this.mob.blockPosition(), this.buildTarget, chasePos.x, chasePos.y, chasePos.z,
                    needsClimb(this.buildTarget), this.mob.onGround()));
        }

        this.mob.getLookControl().setLookAt(
                this.buildTarget.getX() + 0.5, this.buildTarget.getY() + 0.5, this.buildTarget.getZ() + 0.5, 30.0F, 30.0F);

        // ФІКС (не ставив блок при стрибку): підкладаємо підлогу під ноги КОЖЕН тік, поки моб у
        // повітрі (onGround() == false) - а не лише разом з рештою дій раз на
        // BUILD_ACTION_COOLDOWN_TICKS (10 тіків) в блоці нижче. Стара логіка перевіряла
        // feet.below() ДО стрибка - тобто саму землю, на якій моб і так стояв (вона за
        // визначенням завжди суцільна), тож умова "якщо не суцільний" ніколи не спрацьовувала.
        // Правильне місце для нового блоку - це стара позиція під ногами, яка звільняється
        // ПІСЛЯ стрибка; перевіряти це потрібно щотіку, бо вікно "у повітрі" коротке і по
        // 10-тіковому кулдауну його легко проґавити повністю (моб просто впаде назад).
        // v18: АЛЕ не під час БУДЬ-ЯКОГО польоту. Раніше це спрацьовувало на кожен стрибок моба (паркур, гоп на сходинку,
        // нокбек) і ставило блок під самий відрив: стрибок приземлявся на власний блок, а не на платформу. Тепер: піларинг
        // (підйом) - як і було; міст - лише коли моб щойно зійшов з краю й падає (не летить угору); під час паркур-стрибка
        // - ніколи (див. EnemyBreak_N_BuildUtils.allowAirborneFloor / placementVeto).
        boolean pillaring = needsClimb(this.buildTarget);
        boolean allowFloor = EnemyBreak_N_BuildUtils.allowAirborneFloor(this.mob, pillaring);
        if (allowFloor) {
            // v19: null - опора вже є (моб щойно відірвався від меду/піску душ/плити: їхня клітинка і є опорою);
            // раніше тут брали blockPosition().below() і ставили блок ПІД медом.
            BlockPos below = EnemyBreak_N_BuildUtils.floorCellToFill(level, this.mob);
            boolean placedFloor = false;
            if (below != null) {
                placedFloor = EnemyBreak_N_BuildUtils.placeBlock(level, below, this.mob,
                        pillaring ? PlaceReason.PILLAR_FLOOR : PlaceReason.EDGE_CATCH);
            }
            if (BuildDebug.on() && !this.mob.onGround()) {
                final BlockPos dbgBelow = below;
                final boolean dbgPlaced = placedFloor;
                BuildDebug.change(DebugLog.Cat.BUILD, this.mob, "air-floor", (dbgBelow == null ? "—" : String.valueOf(dbgBelow.asLong())) + "|" + dbgPlaced, 10, () ->
                        "ПІДЛОГА-У-ПОВІТРІ дозволено (pillaring=" + pillaring + ") клітинка_під_ногами_для_заповнення="
                                + (dbgBelow == null ? "нема - опора вже є" : BuildDebug.cell(level, dbgBelow) + " -> спроба "
                                + (pillaring ? "PILLAR_FLOOR" : "EDGE_CATCH") + "=" + dbgPlaced) + " | " + BuildDebug.mobBrief(this.mob));
            }
        } else if (BuildDebug.on() && !this.mob.onGround()) {
            BuildDebug.change(DebugLog.Cat.BUILD, this.mob, "air-floor", "заборонено", 20, () ->
                    "ПІДЛОГА-У-ПОВІТРІ ЗАБОРОНЕНО allowAirborneFloor=false (pillaring=" + pillaring + ") | паркур: активний="
                            + com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.GapJumpAssistGoal.isActive(this.mob) + " | " + BuildDebug.mobBrief(this.mob));
        }

        if (needsClimb(this.buildTarget)) {
            BlockPos overhead = EnemyBreak_N_BuildUtils.feetCell(this.mob).above(2);
            if (EnemyBreak_N_BuildUtils.isBreakable(level, overhead)) {
                // v33: стеля над головою - копаємо поступово (щотіку), стоячи на місці; стрибати під нею марно
                this.mob.getNavigation().stop();
                if (EnemyBreak_N_BuildUtils.mineBlock(level, overhead, this.mob) && BuildDebug.on()) {
                    BuildDebug.event(DebugLog.Cat.BUILD, this.mob, "ПІДЙОМ: СТЕЛЮ-ЗЛАМАНО", () -> "overhead=" + BuildDebug.p(overhead)
                            + " | " + BuildDebug.mobBrief(this.mob));
                }
                return;
            }
            if (--this.actionCooldown <= 0) {
                this.actionCooldown = BUILD_ACTION_COOLDOWN_TICKS;
                handleClimb(level);
            }
        } else {
            // v21: міст - темп задає placeBlock (випадкові 4-5 тіків між блоками), а не кулдаун цілі.
            handleBridge(level);
        }

        boolean moveOk = this.mob.getNavigation().moveTo(
                this.buildTarget.getX() + 0.5, this.buildTarget.getY(), this.buildTarget.getZ() + 0.5,
                Run_N_JumpUtils.getRunSpeedModifier(this.mob));
        // ДЕБАГ: чи дав moveTo(buildTarget) реальний шлях. Саме тут видно, що моб "стоїть", бо шлях порожній/1 вузол.
        if (DebugLog.on(DebugLog.Cat.BUILD) && DebugLog.throttle("build-moveto-" + this.mob.getId(), 500L)) {
            DebugLog.log(DebugLog.Cat.BUILD, this.mob, "moveTo(buildTarget=" + this.buildTarget.toShortString() + ")="
                    + moveOk + " | шлях=" + MobDebug.pathBrief(this.mob.getNavigation().getPath())
                    + " | моб=" + this.mob.position() + " onGround=" + this.mob.onGround()
                    + " vel=" + String.format("%.3f", this.mob.getDeltaMovement().horizontalDistance()));
        }
    }

    private boolean needsClimb(BlockPos target) {
        return EnemyBreak_N_BuildUtils.needsClimb(this.mob, target);
    }

    /**
     * Яма: наступний крок сам НЕ суцільний (інакше це DigThroughWallsGoal), і під ним теж немає опори.
     */
    private boolean needsBridge(Level level, BlockPos target) {
        BlockPos step = EnemyBreak_N_BuildUtils.nextHorizontalStep(this.mob, target);
        if (EnemyBreak_N_BuildUtils.isBreakable(level, step)) return false; // стіна - не наша справа
        boolean result = !level.getBlockState(step.below()).isSolid();
        if (BuildDebug.on()) {
            BuildDebug.change(DebugLog.Cat.BUILD, this.mob, "needsBridge", step.asLong() + "|" + result, 40, () ->
                    "НЕОБХІДНІСТЬ-МОСТУ ціль=" + BuildDebug.p(target) + " наступний_горизонтальний_крок=" + BuildDebug.p(step) + " -> " + (result
                            ? "ТАК (під кроком isSolid()=false: " + BuildDebug.cell(level, step.below()) + ")" : "НІ (під кроком isSolid()=true)")
                            + " | " + MobDebug.supportReport(level, step, this.mob.getBbWidth()));
        }
        // ДЕБАГ: чому саме "міст потрібен / не потрібен". Рішення тут ґрунтується на legacy isSolid() блока під
        // кроком, а не на реальній геометрії опори - у логу видно обидва, щоб зловити розбіжність (люки!).
        if (DebugLog.on(DebugLog.Cat.BUILD)) {
            String sig = step.toShortString() + "|" + result;
            if (DebugLog.throttle("build-nb|" + this.mob.getId() + "|" + sig, 3000L)) {
                DebugLog.log(DebugLog.Cat.BUILD, this.mob, "needsBridge(target=" + target.toShortString() + "): step="
                        + step.toShortString() + " -> " + (result ? "ТАК (під кроком isSolid()=false)"
                        : "НІ (під кроком isSolid()=true)") + " | " + MobDebug.supportReport(level, step, this.mob.getBbWidth()));
            }
        }
        return result;
    }

    private void handleClimb(ServerLevel level) {
        BlockPos feet = EnemyBreak_N_BuildUtils.feetCell(this.mob);

        // v33: перепону над головою копає tick() (поступово) - сюди доходимо лише з вільним простором над головою.
        // Підкладання блоку під ноги ПІД ЧАС стрибка тепер робить tick() щотіку (див. вище) -
        // тут лишається тільки сам стрибок, і тільки коли моб дійсно стоїть на землі (інакше
        // getJumpControl().jump() посеред польоту нічого не змінює).
        if (this.mob.onGround()) {
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG BuildPathGoal] climb: стрибок з " + feet); // DEBUG
            if (BuildDebug.on()) {
                BuildDebug.event(DebugLog.Cat.BUILD, this.mob, "ПІДЙОМ: СТРИБОК", () -> "з ноги=" + BuildDebug.p(feet) + " buildTarget=" + BuildDebug.p(this.buildTarget)
                        + " | " + BuildDebug.mobBrief(this.mob));
            }
            com.example.examplemod.debug.HopAudit.noteJumpRequest(this.mob, "BuildPathGoal.climb");
            this.mob.getJumpControl().jump();
        }
    }

    private void handleBridge(ServerLevel level) {
        // v21: між блоками моб не робить зайвої роботи (і не засмічує лог): наступний блок мосту - не раніше, ніж через 4-5 тіків.
        if (!EnemyBreak_N_BuildUtils.canPlaceNow(this.mob, PlaceReason.BRIDGE_STEP, level.getGameTime())) {
            return;
        }
        BlockPos step = EnemyBreak_N_BuildUtils.nextHorizontalStep(this.mob, this.buildTarget);
        BlockPos stepBelow = step.below();

        // v16: моб міг зійти ЦЕНТРОМ за край опори (хітбокс ще на блоці, onGround=true) - наприклад, після стрибка на одиночний
        // блок: інерція виносить центр за край на кілька сотих блока. Тоді blockPosition() - це клітинка ПОВЗ опору, а "наступний
        // крок" лежить за 2 блоки від останнього твердого блока: hasAdjacentSolid() для нього false, placeBlock мовчки відмовляє
        // ("нема суміжного isSolid()-блока для опори"), і моб висить на краю назавжди. Спершу добудовуємо опору під самою
        // клітинкою моба (вона вже дотикається до опори), а наступного циклу міст іде далі звичайним шляхом.
        if (!level.getBlockState(stepBelow).isSolid() && !EnemyBreak_N_BuildUtils.hasAdjacentSolid(level, stepBelow)) {
            BlockPos under = EnemyBreak_N_BuildUtils.feetCell(this.mob).below(); // v19: опора, а не клітинка під медом
            if (!level.getBlockState(under).isSolid() && EnemyBreak_N_BuildUtils.hasAdjacentSolid(level, under)) {
                EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG BuildPathGoal] bridge: моб за краєм опори, спершу блок під ним "
                        + under + " (крок " + step + " не має суміжної опори)"); // DEBUG
                boolean placedUnder = EnemyBreak_N_BuildUtils.placeBlock(level, under, this.mob, PlaceReason.BRIDGE_UNDER_MOB);
                if (BuildDebug.on()) {
                    BuildDebug.event(DebugLog.Cat.BUILD, this.mob, "МІСТ: БЛОК-ПІД-МОБОМ", () -> "моб за краєм опори: крок " + BuildDebug.p(step)
                            + " не має суміжної опори -> спершу блок під клітиною моба " + BuildDebug.cell(level, under) + " поставлено=" + placedUnder
                            + " | " + BuildDebug.mobBrief(this.mob));
                }
                return;
            }
        }

        boolean place = !level.getBlockState(stepBelow).isSolid();
        // v21: handleBridge тепер викликається щотіку (не раз на 10) - лог із тротлінгом, інакше 20 рядків/с на моба.
        DebugLog.logThrottled(DebugLog.Cat.BUILD, this.mob, "handle-bridge|" + this.mob.getId(), 500L,
                () -> "handleBridge: step=" + step.toShortString() + " stepBelow="
                        + stepBelow.toShortString() + " -> " + (place ? "СТАВЛЮ БЛОК" : "НЕ ставлю (isSolid()=true під кроком)")
                        + " | " + MobDebug.supportReport(level, step, this.mob.getBbWidth())
                        + " | моб=" + this.mob.position() + " onGround=" + this.mob.onGround());
        if (place) {
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG BuildPathGoal] bridge: ставлю блок " + stepBelow
                    + " (крок " + step + ")"); // DEBUG
            boolean placedStep = EnemyBreak_N_BuildUtils.placeBlock(level, stepBelow, this.mob, PlaceReason.BRIDGE_STEP);
            if (BuildDebug.on()) {
                BuildDebug.event(DebugLog.Cat.BUILD, this.mob, "МІСТ: КРОК", () -> "наступний_крок=" + BuildDebug.p(step) + " блок_під_ним=" + BuildDebug.cell(level, stepBelow)
                        + " -> спроба BRIDGE_STEP=" + placedStep + (placedStep ? "" : " (див. [PLACE] ВІДМОВА)") + " | buildTarget=" + BuildDebug.p(this.buildTarget)
                        + " | " + BuildDebug.mobBrief(this.mob));
            }
        }
    }

    /**
     * ДЕБАГ: стан цілі для знімка (MobDebug).
     */
    public String debugState() {
        return "buildTarget=" + this.buildTarget + " retargetTimer=" + this.retargetTimer
                + " stuckCheckTimer=" + this.stuckCheckTimer + " actionCooldown=" + this.actionCooldown;
    }

    // v30 DEBUG: контракт BuildGoalDebug (лише читання полів).

    @Override
    public Map<String, String> debugStable() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("buildTarget", BuildDebug.p(this.buildTarget));
        return m;
    }

    @Override
    public String debugVolatile() {
        return debugState();
    }

    @Override
    public String debugStopWhy() {
        return this.dbgStopTick < 0 ? "" : this.dbgStopWhy + "@" + this.dbgStopTick;
    }

    @Override
    public Map<String, BlockPos> debugPoints() {
        Map<String, BlockPos> m = new LinkedHashMap<>();
        if (this.buildTarget != null) m.put("target", this.buildTarget);
        return m;
    }
}