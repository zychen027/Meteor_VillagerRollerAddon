package maxsuperman.addons.roller.modules;

import it.unimi.dsi.fastutil.Pair;
import it.unimi.dsi.fastutil.objects.ObjectIntImmutablePair;
import maxsuperman.addons.roller.gui.screens.EnchantmentSelectScreen;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.entity.player.InteractEntityEvent;
import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WSection;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.input.WDropdown;
import meteordevelopment.meteorclient.gui.widgets.input.WIntEdit;
import meteordevelopment.meteorclient.gui.widgets.input.WTextBox;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.gui.widgets.pressable.WCheckbox;
import meteordevelopment.meteorclient.gui.widgets.pressable.WMinus;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.ISerializable;
import meteordevelopment.meteorclient.utils.misc.Names;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.EnchantmentLevelEntry;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.SetTradeOffersS2CPacket;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.EnchantmentTags;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.village.TradeOffer;
import net.minecraft.village.TradeOfferList;
import net.minecraft.village.VillagerProfession;
import org.apache.commons.io.FilenameUtils;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class VillagerRoller extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgSound = settings.createGroup("提示音");
    private final SettingGroup sgChatFeedback = settings.createGroup("聊天反馈", false);

    public enum BreakMode {
        Normal,
        CivBreak,
        PacketMine
    }

    private final Setting<Boolean> disableIfFound = sgGeneral.add(new BoolSetting.Builder()
        .name("找到后禁用")
        .description("找到目标附魔后禁用该附魔项")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> disconnectIfFound = sgGeneral.add(new BoolSetting.Builder()
        .name("找到后断开连接")
        .description("找到列表中的目标附魔后断开与服务器的连接")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> saveListToConfig = sgGeneral.add(new BoolSetting.Builder()
        .name("保存列表到配置")
        .description("切换是否将刷取列表保存和加载到配置及剪贴板")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> actionDelay = sgGeneral.add(new IntSetting.Builder()
        .name("操作延迟")
        .description("破坏和放置动作之间的延迟（毫秒）。有助于绕过防作弊。")
        .defaultValue(100)
        .min(0)
        .sliderRange(0, 500)
        .build()
    );

    private final Setting<BreakMode> breakMode = sgGeneral.add(new EnumSetting.Builder<BreakMode>()
        .name("破坏模式")
        .description("破坏讲台的方式")
        .defaultValue(BreakMode.Normal)
        .build()
    );

    private final Setting<Double> packetMineDamage = sgGeneral.add(new DoubleSetting.Builder()
        .name("PacketMine伤害倍率")
        .description("发包挖掘的伤害倍率，大于1可提前发包绕过Grim防作弊")
        .defaultValue(1.38)
        .min(1.0)
        .sliderRange(1.0, 2.0)
        .visible(() -> breakMode.get() == BreakMode.PacketMine)
        .build()
    );

    private final Setting<Boolean> bypassGround = sgGeneral.add(new BoolSetting.Builder()
        .name("地面状态绕过")
        .description("发送STOP包时发送虚假落地包绕过Grim检测")
        .defaultValue(true)
        .visible(() -> breakMode.get() == BreakMode.PacketMine)
        .build()
    );

    private final Setting<Boolean> enablePlaySound = sgGeneral.add(new BoolSetting.Builder()
        .name("启用提示音")
        .description("找到目标交易时播放提示音")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<SoundEvent>> sound = sgSound.add(new SoundEventListSetting.Builder()
        .name("播放的声音")
        .description("找到目标交易时播放的提示音（如果启用）")
        .defaultValue(Collections.singletonList(SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK))
        .build()
    );

    private final Setting<Double> soundPitch = sgSound.add(new DoubleSetting.Builder()
        .name("提示音音调")
        .description("播放提示音的音调")
        .defaultValue(1.0)
        .min(0)
        .sliderRange(0, 8)
        .build()
    );

    private final Setting<Double> soundVolume = sgSound.add(new DoubleSetting.Builder()
        .name("提示音音量")
        .description("播放提示音的音量")
        .defaultValue(1.0)
        .min(0)
        .sliderRange(0, 1)
        .build()
    );

    private final Setting<Boolean> pauseOnScreen = sgGeneral.add(new BoolSetting.Builder()
        .name("屏幕打开时暂停")
        .description("如果打开了任何界面则暂停刷取")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> headRotateOnPlace = sgGeneral.add(new BoolSetting.Builder()
        .name("放置时旋转视角")
        .description("放置方块时是否看向方块？")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> failedToPlaceDelay = sgGeneral.add(new IntSetting.Builder()
        .name("放置失败延迟")
        .description("方块放置失败后的延迟（毫秒）")
        .defaultValue(1500)
        .min(0)
        .sliderRange(0, 10000)
        .build()
    );

    private final Setting<Boolean> failedToPlaceDisable = sgGeneral.add(new BoolSetting.Builder()
        .name("放置失败禁用模块")
        .description("如果方块放置失败则禁用刷取模块")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> maxProfessionWaitTime = sgGeneral.add(new IntSetting.Builder()
        .name("最大职业等待时间")
        .description("等待村民获得职业的最大时间（毫秒）。0 = 无限制。")
        .defaultValue(0)
        .min(0)
        .sliderRange(0, 10000)
        .build()
    );

    private final Setting<Boolean> onlyTradeable = sgGeneral.add(new BoolSetting.Builder()
        .name("仅可交易")
        .description("隐藏未标记为可交易的附魔")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> sortEnchantments = sgGeneral.add(new BoolSetting.Builder()
        .name("附魔排序")
        .description("按名称排序显示附魔")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> interactRetry = sgGeneral.add(new IntSetting.Builder()
        .name("交互重试")
        .description("如果服务器未确认村民交互数据包，则在经过指定刻度后重新发送。0 = 无重试。")
        .defaultValue(0)
        .min(0)
        .sliderRange(0, 200)
        .build()
    );

    private final Setting<Boolean> cfSetup = sgChatFeedback.add(new BoolSetting.Builder()
        .name("初始提示")
        .description("开始时的操作提示（否则在模块列表状态中显示）")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> cfPausedOnScreen = sgChatFeedback.add(new BoolSetting.Builder()
        .name("屏幕暂停提示")
        .description("刷取已暂停，与村民交互以继续")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> cfLowerLevel = sgChatFeedback.add(new BoolSetting.Builder()
        .name("发现低等级提示")
        .description("找到附魔 %s 但不是最高等级：%d（最高）> %d（找到）")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> cfTooExpensive = sgChatFeedback.add(new BoolSetting.Builder()
        .name("发现太贵提示")
        .description("找到附魔 %s 但价格过高：%s（最高价格）< %d（花费）")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> cfIgnored = sgChatFeedback.add(new BoolSetting.Builder()
        .name("发现不在列表提示")
        .description("找到附魔 %s 但不在列表中。")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> cfProfessionTimeout = sgChatFeedback.add(new BoolSetting.Builder()
        .name("职业超时提示")
        .description("村民在指定时间内未获得职业")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> cfPlaceFailed = sgChatFeedback.add(new BoolSetting.Builder()
        .name("放置失败提示")
        .description("放置失败，无法放置或无法将讲台移至快捷栏（仍会触发放置失败相关设置）")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> cfDiscrepancy = sgChatFeedback.add(new BoolSetting.Builder()
        .name("状态异常提示")
        .description("刷取器进入了意外状态（可能是防作弊插件干扰）")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> cfSentRetryInteract = sgChatFeedback.add(new BoolSetting.Builder()
        .name("发送重试交互提示")
        .description("提示服务器丢弃了初始交互数据包，已发送额外数据包。")
        .defaultValue(true)
        .build()
    );

    private enum State {
        DISABLED, WAITING_FOR_TARGET_BLOCK, WAITING_FOR_TARGET_VILLAGER, ROLLING_BREAKING_BLOCK, ROLLING_WAITING_FOR_VILLAGER_PROFESSION_CLEAR, ROLLING_PLACING_BLOCK, ROLLING_WAITING_FOR_VILLAGER_PROFESSION_NEW, ROLLING_WAITING_FOR_VILLAGER_TRADES
    }

    private static final Path CONFIG_PATH = MeteorClient.FOLDER.toPath().resolve("VillagerRoller");

    private State currentState = State.DISABLED;
    private VillagerEntity rollingVillager;
    private BlockPos rollingBlockPos;
    private Block rollingBlock;
    private final List<RollingEnchantment> searchingEnchants = new ArrayList<>();
    private long failedToPlacePrevMsg = System.currentTimeMillis();
    private long currentProfessionWaitTime;
    private long waitingForClearTicks = 0;
    private long waitingForTradesTicks = 0;
    private long lastActionTime = 0;

    // PacketMine 状态变量
    private boolean packetMineStarted = false;
    private long packetMineStartTime = 0;

    // 反射缓存：用于绕过 1.21.8 的私有化限制获取发包序列号
    private static Method getPendingUpdateManagerMethod;
    private static Method incrementSequenceMethod;
    private static Method closeMethod;

    static {
        try {
            for (Method m : ClientWorld.class.getDeclaredMethods()) {
                if (m.getReturnType().getSimpleName().equals("PendingUpdateManager") && m.getParameterCount() == 0) {
                    m.setAccessible(true);
                    getPendingUpdateManagerMethod = m;
                    break;
                }
            }
            if (getPendingUpdateManagerMethod != null) {
                Class<?> pumClass = getPendingUpdateManagerMethod.getReturnType();
                for (Method m : pumClass.getDeclaredMethods()) {
                    if (m.getReturnType() == int.class && m.getParameterCount() == 0) {
                        m.setAccessible(true);
                        incrementSequenceMethod = m;
                    }
                    if (m.getName().equals("close") && m.getParameterCount() == 0) {
                        m.setAccessible(true);
                        closeMethod = m;
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("VillagerRoller: 反射获取序列号方法失败");
            e.printStackTrace();
        }
    }

    public VillagerRoller() {
        super(Categories.Misc, "villager-roller", "村民交易刷取");
    }

    @Override
    public void onActivate() {
        if (toggleOnBindRelease) {
            toggleOnBindRelease = false;
            if (cfSetup.get()) {
                warning("你开启了 '按键释放时切换'，为了免去你的麻烦，我已将其关闭");
            }
        }
        currentState = State.WAITING_FOR_TARGET_BLOCK;
        lastActionTime = System.currentTimeMillis();
        if (cfSetup.get()) {
            info("攻击你想要刷取的方块");
        }
    }

    @Override
    public void onDeactivate() {
        currentState = State.DISABLED;
    }

    @Override
    public String getInfoString() {
        return currentState.toString();
    }

    @Override
    public NbtCompound toTag() {
        NbtCompound tag = super.toTag();
        if (saveListToConfig.get()) {
            NbtList l = new NbtList();
            for (RollingEnchantment e : searchingEnchants) {
                l.add(e.toTag());
            }
            tag.put("rolling", l);
        }
        return tag;
    }

    @Override
    public Module fromTag(NbtCompound tag) {
        super.fromTag(tag);
        if (saveListToConfig.get()) {
            NbtList l = tag.getListOrEmpty("rolling");
            searchingEnchants.clear();
            for (NbtElement e : l) {
                if (e.getType() != NbtElement.COMPOUND_TYPE) {
                    info("无效的列表元素");
                    continue;
                }
                searchingEnchants.add(new RollingEnchantment().fromTag((NbtCompound) e));
            }
        }
        return this;
    }

    private boolean loadSearchingFromFile(File f) {
        if (!f.exists() || !f.canRead()) {
            error("文件不存在或无法加载");
            return false;
        }
        NbtCompound r = null;
        try {
            r = NbtIo.read(f.toPath());
        } catch (IOException e) {
            e.printStackTrace();
        }
        if (r == null) {
            error("从文件加载NBT失败");
            return false;
        }
        NbtList l = r.getListOrEmpty("rolling");
        searchingEnchants.clear();
        for (NbtElement e : l) {
            if (e.getType() != NbtElement.COMPOUND_TYPE) {
                error("无效的列表元素");
                return false;
            }
            searchingEnchants.add(new RollingEnchantment().fromTag((NbtCompound) e));
        }
        return true;
    }

    public boolean saveSearchingToFile(File f) {
        NbtList l = new NbtList();
        for (RollingEnchantment e : searchingEnchants) {
            l.add(e.toTag());
        }
        NbtCompound c = new NbtCompound();
        c.put("rolling", l);
        if (Files.notExists(f.getParentFile().toPath()) && !f.getParentFile().mkdirs()) {
            error("创建目录失败");
            return false;
        }
        try {
            NbtIo.write(c, f.toPath());
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
        return true;
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList list = theme.verticalList();
        fillWidget(theme, list);
        return list;
    }

    private void fillWidget(GuiTheme theme, WVerticalList list) {
        WSection loadDataSection = list.add(theme.section("配置保存")).expandX().widget();
        WTable control = loadDataSection.add(theme.table()).expandX().widget();

        WTextBox savedConfigName = control.add(theme.textBox("default")).expandWidgetX().expandCellX().expandX().widget();
        WButton save = control.add(theme.button("保存")).expandX().widget();
        save.action = () -> {
            if (saveSearchingToFile(new File(new File(MeteorClient.FOLDER, "VillagerRoller"), savedConfigName.get() + ".nbt"))) {
                info("保存成功");
            } else {
                error("保存失败");
            }
            list.clear();
            fillWidget(theme, list);
        };
        control.row();

        ArrayList<String> configs = new ArrayList<>();
        if (Files.notExists(CONFIG_PATH)) {
            if (!CONFIG_PATH.toFile().mkdirs()) error("创建目录失败 [{}]", CONFIG_PATH);
        } else {
            try (DirectoryStream<Path> configDir = Files.newDirectoryStream(CONFIG_PATH)) {
                for (Path config : configDir) {
                    configs.add(FilenameUtils.removeExtension(config.getFileName().toString()));
                }
            } catch (IOException e) {
                error("读取目录失败", e);
            }
        }

        if (!configs.isEmpty()) {
            WDropdown<String> loadedConfigName = control.add(theme.dropdown(configs.toArray(new String[0]), "default")).expandWidgetX().expandCellX().expandX().widget();
            WButton load = control.add(theme.button("加载")).expandX().widget();
            load.action = () -> {
                if (loadSearchingFromFile(new File(new File(MeteorClient.FOLDER, "VillagerRoller"), loadedConfigName.get() + ".nbt"))) {
                    list.clear();
                    fillWidget(theme, list);
                    info("加载成功");
                } else {
                    error("加载文件失败。");
                }
            };
        }

        WSection enchantments = list.add(theme.section("附魔列表")).expandX().widget();
        WTable table = enchantments.add(theme.table()).expandX().widget();

        table.add(theme.item(Items.BOOK.getDefaultStack()));
        table.add(theme.label("附魔"));
        table.add(theme.label("等级"));
        table.add(theme.label("价格"));
        table.add(theme.label("启用"));
        table.add(theme.label("移除"));
        table.row();

        if (sortEnchantments.get()) {
            searchingEnchants.removeIf(ench -> ench.enchantment == null);
            searchingEnchants.sort(Comparator.comparing(o -> o.enchantment));
        }

        Optional<Registry<Enchantment>> reg;
        if (mc.world != null) {
            reg = mc.world.getRegistryManager().getOptional(RegistryKeys.ENCHANTMENT);
        } else {
            reg = Optional.empty();
        }

        for (int i = 0; i < searchingEnchants.size(); i++) {
            RollingEnchantment e = searchingEnchants.get(i);
            Optional<RegistryEntry.Reference<Enchantment>> en;
            if (reg.isPresent()) {
                en = reg.get().getEntry(e.enchantment);
            } else {
                en = Optional.empty();
            }
            final int si = i;

            ItemStack book = Items.ENCHANTED_BOOK.getDefaultStack();
            int maxlevel = 255;
            if (en.isPresent()) {
                book = EnchantmentHelper.getEnchantedBookWith(new EnchantmentLevelEntry(en.get(), en.get().value().getMaxLevel()));
                maxlevel = en.get().value().getMaxLevel();
            }

            table.add(theme.item(book));

            WHorizontalList label = theme.horizontalList();
            WButton c = label.add(theme.button("更改")).widget();
            c.action = () -> mc.setScreen(new EnchantmentSelectScreen(theme, onlyTradeable.get(), sel -> {
                searchingEnchants.set(si, sel);
                list.clear();
                fillWidget(theme, list);
            }));
            if (en.isPresent()) {
                label.add(theme.label(Names.get(en.get())));
            } else {
                label.add(theme.label(e.enchantment.toString()));
            }
            table.add(label);

            WIntEdit lev = table.add(theme.intEdit(e.minLevel, 0, maxlevel, true)).minWidth(40).expandX().widget();
            lev.action = () -> e.minLevel = lev.get();
            lev.tooltip = "最低附魔等级，0表示仅限最高可能等级（自定义时0相当于1）";

            WHorizontalList costbox = table.add(theme.horizontalList()).minWidth(50).expandX().widget();
            WIntEdit cost = costbox.add(theme.intEdit(e.maxCost, 0, 64, false)).minWidth(40).expandX().widget();
            cost.action = () -> e.maxCost = cost.get();
            cost.tooltip = "最大绿宝石价格，0表示无限制";

            WButton setOptimal = costbox.add(theme.button("O")).widget();
            setOptimal.tooltip = "设置为最优价格 (2 + maxLevel*3)（宝藏附魔翻倍）（如果已知）";
            setOptimal.action = () -> {
                list.clear();
                en.ifPresent(enchantmentReference -> e.maxCost = getMinimumPrice(enchantmentReference));
                fillWidget(theme, list);
            };

            WCheckbox enabled = table.add(theme.checkbox(e.enabled)).widget();
            enabled.action = () -> e.enabled = enabled.checked;
            enabled.tooltip = "是否启用？";

            WMinus del = table.add(theme.minus()).widget();
            del.action = () -> {
                list.clear();
                searchingEnchants.remove(e);
                fillWidget(theme, list);
            };

            table.row();
        }

        WTable controls = list.add(theme.table()).expandX().widget();

        WButton removeAll = controls.add(theme.button("移除全部")).expandX().widget();
        removeAll.action = () -> {
            list.clear();
            searchingEnchants.clear();
            fillWidget(theme, list);
        };

        WButton add = controls.add(theme.button("添加")).expandX().widget();
        add.action = () -> mc.setScreen(new EnchantmentSelectScreen(theme, onlyTradeable.get(), e -> {
            e.minLevel = 1;
            e.maxCost = 64;
            e.enabled = true;
            searchingEnchants.add(e);
            list.clear();
            fillWidget(theme, list);
        }));

        WButton addAll = controls.add(theme.button("添加全部")).expandX().widget();
        addAll.action = () -> {
            list.clear();
            searchingEnchants.clear();
            if (reg.isPresent()) {
                for (RegistryEntry<Enchantment> e : getEnchants(onlyTradeable.get())) {
                    searchingEnchants.add(new RollingEnchantment(reg.get().getId(e.value()), e.value().getMaxLevel(), getMinimumPrice(e), true));
                }
            }
            fillWidget(theme, list);
        };

        controls.row();

        WButton setOptimalForAll = controls.add(theme.button("全部设为最优价格")).expandX().widget();
        setOptimalForAll.action = () -> {
            list.clear();
            if (reg.isPresent()) {
                for (RollingEnchantment e : searchingEnchants) {
                    reg.get().getEntry(e.enchantment).ifPresent(enchantmentReference -> e.maxCost = getMinimumPrice(enchantmentReference));
                }
            }
            fillWidget(theme, list);
        };

        WButton priceBumpUp = controls.add(theme.button("全部价格 +1")).expandX().widget();
        priceBumpUp.action = () -> {
            list.clear();
            for (RollingEnchantment e : searchingEnchants) {
                if (e.maxCost < 64) e.maxCost++;
            }
            fillWidget(theme, list);
        };

        WButton priceBumpDown = controls.add(theme.button("全部价格 -1")).expandX().widget();
        priceBumpDown.action = () -> {
            list.clear();
            for (RollingEnchantment e : searchingEnchants) {
                if (e.maxCost > 0) e.maxCost--;
            }
            fillWidget(theme, list);
        };

        controls.row();

        WButton setZeroForAll = controls.add(theme.button("全部设为零价格")).expandX().widget();
        setZeroForAll.action = () -> {
            list.clear();
            for (RollingEnchantment e : searchingEnchants) {
                e.maxCost = 0;
            }
            fillWidget(theme, list);
        };

        WButton enableAll = controls.add(theme.button("全部启用")).expandX().widget();
        enableAll.action = () -> {
            list.clear();
            for (RollingEnchantment e : searchingEnchants) {
                e.enabled = true;
            }
            fillWidget(theme, list);
        };

        WButton disableAll = controls.add(theme.button("全部禁用")).expandX().widget();
        disableAll.action = () -> {
            list.clear();
            for (RollingEnchantment e : searchingEnchants) {
                e.enabled = false;
            }
            fillWidget(theme, list);
        };

        controls.row();
    }

    public List<RegistryEntry<Enchantment>> getEnchants(boolean onlyTradeable) {
        if (mc.world == null) {
            return Collections.emptyList();
        }
        var reg = mc.world.getRegistryManager().getOptional(RegistryKeys.ENCHANTMENT);
        if (reg.isEmpty()) {
            return Collections.emptyList();
        }
        List<RegistryEntry<Enchantment>> available = new ArrayList<>();
        if (onlyTradeable) {
            var i = reg.get().iterateEntries(EnchantmentTags.TRADEABLE);
            i.iterator().forEachRemaining(available::add);
            return available;
        } else {
            for (var a : reg.get().getIndexedEntries()) {
                available.add(a);
            }
            return available;
        }
    }

    public static int getMinimumPrice(RegistryEntry<Enchantment> e) {
        if (e == null) return 0;
        return e.isIn(EnchantmentTags.DOUBLE_TRADE_PRICE) ? (2 + 3 * e.value().getMaxLevel()) * 2 : 2 + 3 * e.value().getMaxLevel();
    }

    public void triggerInteract() {
        if (pauseOnScreen.get() && mc.currentScreen != null) {
            if (cfPausedOnScreen.get()) {
                info("刷取已暂停，与村民交互以继续");
            }
        } else {
            Vec3d playerPos = mc.player.getEyePos();
            Vec3d villagerPos = rollingVillager.getEyePos();
            EntityHitResult entityHitResult = ProjectileUtil.raycast(mc.player, playerPos, villagerPos, rollingVillager.getBoundingBox(), Entity::canHit, playerPos.squaredDistanceTo(villagerPos));

            if (entityHitResult == null) {
                mc.interactionManager.interactEntity(mc.player, rollingVillager, Hand.MAIN_HAND);
                waitingForTradesTicks = 0;
            } else {
                ActionResult actionResult = mc.interactionManager.interactEntityAtLocation(mc.player, rollingVillager, entityHitResult, Hand.MAIN_HAND);
                if (!actionResult.isAccepted()) {
                    mc.interactionManager.interactEntity(mc.player, rollingVillager, Hand.MAIN_HAND);
                    waitingForTradesTicks = 0;
                } else {
                    waitingForTradesTicks = 0;
                }
            }
        }
    }

    public List<Pair<RegistryEntry<Enchantment>, Integer>> getEnchants(ItemStack stack) {
        List<Pair<RegistryEntry<Enchantment>, Integer>> ret = new ArrayList<>();
        for (var e : EnchantmentHelper.getEnchantments(stack).getEnchantmentEntries()) {
            ret.add(ObjectIntImmutablePair.of(e.getKey(), e.getIntValue()));
        }
        return ret;
    }

    @EventHandler
    private void onReceivePacket(PacketEvent.Receive event) {
        if (currentState != State.ROLLING_WAITING_FOR_VILLAGER_TRADES) return;
        if (!(event.packet instanceof SetTradeOffersS2CPacket p)) return;
        mc.executeSync(() -> triggerTradeCheck(p.getOffers()));
    }

    public void triggerTradeCheck(TradeOfferList l) {
        for (TradeOffer offer : l) {
            ItemStack sellItem = offer.getSellItem();
            if (!sellItem.isOf(Items.ENCHANTED_BOOK) || sellItem.get(DataComponentTypes.STORED_ENCHANTMENTS) == null) continue;

            for (Pair<RegistryEntry<Enchantment>, Integer> enchant : getEnchants(sellItem)) {
                int enchantLevel = enchant.right();
                var reg = mc.world.getRegistryManager().getOrThrow(RegistryKeys.ENCHANTMENT);
                String enchantIdString = reg.getId(enchant.key().value()).toString();
                String enchantName = Names.get(enchant.key());
                boolean found = false;

                for (RollingEnchantment e : searchingEnchants) {
                    if (!e.enabled || !e.enchantment.toString().equals(enchantIdString)) continue;
                    found = true;

                    if (e.minLevel <= 0) {
                        int ml = enchant.key().value().getMaxLevel();
                        if (enchantLevel < ml) {
                            if (cfLowerLevel.get()) {
                                info(String.format("找到附魔 %s 但不是最高等级：%d（最高）> %d（找到）", enchantName, ml, enchantLevel));
                            }
                            continue;
                        }
                    } else if (e.minLevel > enchantLevel) {
                        if (cfLowerLevel.get()) {
                            info(String.format("找到附魔 %s 但等级过低：%d（要求等级）> %d（刷取等级）", enchantName, e.minLevel, enchantLevel));
                        }
                        continue;
                    }

                    if (e.maxCost > 0 && offer.getOriginalFirstBuyItem().getCount() > e.maxCost) {
                        if (cfTooExpensive.get()) {
                            info(String.format("找到附魔 %s 但价格过高：%s（最高价格）< %d（花费）", enchantName, e.maxCost, offer.getOriginalFirstBuyItem().getCount()));
                        }
                        continue;
                    }

                    if (disableIfFound.get()) e.enabled = false;
                    toggle();

                    if (enablePlaySound.get() && !sound.get().isEmpty()) {
                        mc.getSoundManager().play(PositionedSoundInstance.master(sound.get().get(0), soundPitch.get().floatValue(), soundVolume.get().floatValue()));
                    }

                    if (disconnectIfFound.get()) {
                        String levelText = (enchantLevel > 1 || enchant.key().value().getMaxLevel() > 1) ? " " + enchantLevel : "";
                        String message = String.format(
                            "%s[%s%s%s] 找到附魔 %s%s%s%s 价格为 %s%d%s 绿宝石，已自动断开连接。",
                            Formatting.GRAY, Formatting.GREEN, title, Formatting.GRAY, Formatting.WHITE, enchantName, levelText, Formatting.GRAY, Formatting.WHITE, offer.getOriginalFirstBuyItem().getCount(), Formatting.GRAY
                        );
                        mc.getNetworkHandler().getConnection().disconnect(Text.of(message));
                    }
                    break;
                }

                if (!found && cfIgnored.get()) {
                    info(String.format("找到附魔 %s 但不在列表中。", enchantName));
                }
            }
        }
        mc.player.closeHandledScreen();
        currentState = State.ROLLING_BREAKING_BLOCK;
        lastActionTime = System.currentTimeMillis();
        packetMineStarted = false;
    }

    @EventHandler
    private void onInteractEntity(InteractEntityEvent event) {
        if (currentState != State.WAITING_FOR_TARGET_VILLAGER) return;
        if (!(event.entity instanceof VillagerEntity villager)) return;
        rollingVillager = villager;
        currentState = State.ROLLING_BREAKING_BLOCK;
        lastActionTime = System.currentTimeMillis();
        packetMineStarted = false;
        if (cfSetup.get()) {
            info("已获取目标村民");
        }
        event.cancel();
    }

    @EventHandler(priority = EventPriority.HIGH)
    private void onStartBreakingBlockEvent(StartBreakingBlockEvent event) {
        if (currentState != State.WAITING_FOR_TARGET_BLOCK) return;
        rollingBlockPos = event.blockPos;
        rollingBlock = mc.world.getBlockState(rollingBlockPos).getBlock();
        currentState = State.WAITING_FOR_TARGET_VILLAGER;

        if (cfSetup.get()) {
            info("刷取方块已选择，现在与你想刷取的村民交互");
        }
    }

    private void placeFailed(String msg) {
        if (failedToPlacePrevMsg + failedToPlaceDelay.get() <= System.currentTimeMillis()) {
            if (cfPlaceFailed.get()) {
                info(msg);
            }
            failedToPlacePrevMsg = System.currentTimeMillis();
        }
        if (failedToPlaceDisable.get()) toggle();
    }

    // ========================= PacketMine 相关方法移植 =========================

    private Direction getClickSide(BlockPos pos) {
        Vec3d eyePos = mc.player.getEyePos();
        Vec3d centerPos = pos.toCenterPos();
        Vec3d diff = centerPos.subtract(eyePos);
        double absX = Math.abs(diff.x);
        double absY = Math.abs(diff.y);
        double absZ = Math.abs(diff.z);
        if (absX > absY && absX > absZ) return diff.x > 0 ? Direction.EAST : Direction.WEST;
        if (absY > absZ) return diff.y > 0 ? Direction.UP : Direction.DOWN;
        return diff.z > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private void sendSequencedAction(BlockPos pos, PlayerActionC2SPacket.Action action, Direction direction) {
        if (mc.world == null || mc.player == null || mc.getNetworkHandler() == null) return;
        try {
            if (getPendingUpdateManagerMethod != null && incrementSequenceMethod != null) {
                Object pum = getPendingUpdateManagerMethod.invoke(mc.world);
                int sequence = (int) incrementSequenceMethod.invoke(pum);
                mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(action, pos, direction, sequence));
                
                if (pum instanceof AutoCloseable) {
                    ((AutoCloseable) pum).close();
                } else if (closeMethod != null) {
                    closeMethod.invoke(pum);
                }
            } else {
                mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(action, pos, direction, 0));
            }
        } catch (Exception e) {
            mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(action, pos, direction, 0));
        }
    }

    // 修复：使用 Identifier 转换获取附魔条目
    private RegistryEntry<Enchantment> getEnchantmentEntry(RegistryKey<Enchantment> key) {
        if (mc.world == null) return null;
        return mc.world.getRegistryManager().getOrThrow(RegistryKeys.ENCHANTMENT).getEntry(key.getValue()).orElse(null);
    }

    private int getTool(BlockPos pos) {
        if (mc.player == null || mc.world == null) return -1;
        int index = -1;
        float currentFastest = 1.0f;
        RegistryEntry<Enchantment> effEntry = getEnchantmentEntry(Enchantments.EFFICIENCY);
        
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!stack.isEmpty()) {
                float speed = stack.getMiningSpeedMultiplier(mc.world.getBlockState(pos));
                int effLevel = effEntry != null ? EnchantmentHelper.getLevel(effEntry, stack) : 0;
                if (effLevel + speed > currentFastest) {
                    currentFastest = effLevel + speed;
                    index = i;
                }
            }
        }
        return index;
    }

    private float getMineTicks(int slot, BlockPos pos) {
        if (mc.world == null || mc.player == null) return 20f;
        BlockState state = mc.world.getBlockState(pos);
        float hardness = state.getHardness(mc.world, pos);
        if (hardness < 0f) return Float.MAX_VALUE;
        if (hardness == 0f) return 1f;

        ItemStack stack = slot == -1 ? ItemStack.EMPTY : mc.player.getInventory().getStack(slot);
        boolean canHarvest = stack.isSuitableFor(state);
        float speed = stack.getMiningSpeedMultiplier(state);

        RegistryEntry<Enchantment> effEntry = getEnchantmentEntry(Enchantments.EFFICIENCY);
        int efficiency = effEntry != null ? EnchantmentHelper.getLevel(effEntry, stack) : 0;
        
        if (efficiency > 0 && speed > 1f) {
            speed += (efficiency * efficiency + 1);
        }

        if (mc.player.hasStatusEffect(StatusEffects.HASTE)) {
            int amp = mc.player.getStatusEffect(StatusEffects.HASTE).getAmplifier();
            speed *= 1f + (amp + 1) * 0.2f;
        }

        if (mc.player.hasStatusEffect(StatusEffects.MINING_FATIGUE)) {
            int amp = mc.player.getStatusEffect(StatusEffects.MINING_FATIGUE).getAmplifier();
            switch (amp) {
                case 0: speed *= 0.3f; break;
                case 1: speed *= 0.09f; break;
                case 2: speed *= 0.0027f; break;
                default: speed *= 0.00081f; break;
            }
        }

        float damage = speed / hardness / (canHarvest ? 30f : 100f);
        if (damage <= 0f) return Float.MAX_VALUE;
        return 1f / damage;
    }

    // =========================================================================

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        switch (currentState) {
            case ROLLING_BREAKING_BLOCK -> {
                if (System.currentTimeMillis() - lastActionTime < actionDelay.get()) return;

                if (mc.world.getBlockState(rollingBlockPos).isAir()) {
                    currentState = State.ROLLING_WAITING_FOR_VILLAGER_PROFESSION_CLEAR;
                    waitingForClearTicks = 0;
                    packetMineStarted = false;
                } else {
                    switch (breakMode.get()) {
                        case Normal -> {
                            if (!BlockUtils.breakBlock(rollingBlockPos, true)) {
                                error("无法破坏指定方块");
                                toggle();
                            }
                        }
                        case CivBreak -> {
                            sendSequencedAction(rollingBlockPos, PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, Direction.DOWN);
                        }
                        case PacketMine -> {
                            if (!packetMineStarted) {
                                int bestSlot = getTool(rollingBlockPos);
                                int prevSlot = mc.player.getInventory().getSelectedSlot();
                                if (bestSlot != -1) InvUtils.swap(bestSlot, true);
                                
                                sendSequencedAction(rollingBlockPos, PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, getClickSide(rollingBlockPos));
                                mc.player.swingHand(Hand.MAIN_HAND);
                                
                                if (bestSlot != -1) InvUtils.swap(prevSlot, true);
                                
                                packetMineStarted = true;
                                packetMineStartTime = System.currentTimeMillis();
                            } else {
                                long elapsed = System.currentTimeMillis() - packetMineStartTime;
                                float requiredTicks = getMineTicks(getTool(rollingBlockPos), rollingBlockPos);
                                double requiredMs = (requiredTicks / packetMineDamage.get()) * 50.0;
                                
                                if (elapsed >= requiredMs) {
                                    int bestSlot = getTool(rollingBlockPos);
                                    int prevSlot = mc.player.getInventory().getSelectedSlot();
                                    if (bestSlot != -1) InvUtils.swap(bestSlot, true);

                                    if (bypassGround.get() && !mc.player.isGliding()) {
                                        mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.Full(
                                            mc.player.getX(), mc.player.getY() + 1.0E-9, mc.player.getZ(),
                                            mc.player.getYaw(), mc.player.getPitch(),
                                            true, mc.player.horizontalCollision
                                        ));
                                    }

                                    sendSequencedAction(rollingBlockPos, PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, getClickSide(rollingBlockPos));
                                    mc.player.swingHand(Hand.MAIN_HAND);
                                    
                                    if (bestSlot != -1) InvUtils.swap(prevSlot, true);
                                    
                                    packetMineStarted = false;
                                }
                            }
                        }
                    }
                }
            }
            case ROLLING_WAITING_FOR_VILLAGER_PROFESSION_CLEAR -> {
                waitingForClearTicks++;
                if (waitingForClearTicks > 100) {
                    currentState = State.ROLLING_BREAKING_BLOCK;
                    lastActionTime = System.currentTimeMillis();
                    packetMineStarted = false;
                    waitingForClearTicks = 0;
                    return;
                }

                if (mc.world.getBlockState(rollingBlockPos).isOf(rollingBlock)) {
                    currentState = State.ROLLING_BREAKING_BLOCK;
                    lastActionTime = System.currentTimeMillis();
                    packetMineStarted = false;
                    return;
                }
                
                if (mc.world.getBlockState(rollingBlockPos).isAir()) {
                    rollingVillager.getVillagerData().profession().getKey().ifPresent(profession -> {
                        if (profession == VillagerProfession.NONE) {
                            currentState = State.ROLLING_PLACING_BLOCK;
                            lastActionTime = System.currentTimeMillis();
                        }
                    });
                }
            }
            case ROLLING_PLACING_BLOCK -> {
                if (System.currentTimeMillis() - lastActionTime < actionDelay.get()) return;
                
                if (!mc.world.getBlockState(rollingBlockPos).isAir()) {
                    currentState = State.ROLLING_BREAKING_BLOCK;
                    lastActionTime = System.currentTimeMillis();
                    packetMineStarted = false;
                    return;
                }

                FindItemResult item = InvUtils.findInHotbar(rollingBlock.asItem());
                if (!item.found()) {
                    placeFailed("快捷栏中未找到讲台");
                    return;
                }
                if (!BlockUtils.canPlace(rollingBlockPos, true)) {
                    placeFailed("无法放置讲台");
                    return;
                }
                if (!BlockUtils.place(rollingBlockPos, item, headRotateOnPlace.get(), 5)) {
                    placeFailed("放置讲台失败");
                    return;
                }
                currentState = State.ROLLING_WAITING_FOR_VILLAGER_PROFESSION_NEW;
                if (maxProfessionWaitTime.get() > 0) {
                    currentProfessionWaitTime = System.currentTimeMillis();
                }
            }
            case ROLLING_WAITING_FOR_VILLAGER_PROFESSION_NEW -> {
                if (maxProfessionWaitTime.get() > 0 && (currentProfessionWaitTime + maxProfessionWaitTime.get() <= System.currentTimeMillis())) {
                    if (cfProfessionTimeout.get()) {
                        info("村民在指定时间内未获得职业");
                    }
                    currentState = State.ROLLING_BREAKING_BLOCK;
                    lastActionTime = System.currentTimeMillis();
                    packetMineStarted = false;
                    return;
                }
                
                if (mc.world.getBlockState(rollingBlockPos) == Blocks.AIR.getDefaultState()) {
                    placeFailed("讲台放置被服务器撤回，重新尝试破坏");
                    currentState = State.ROLLING_BREAKING_BLOCK; 
                    lastActionTime = System.currentTimeMillis();
                    packetMineStarted = false;
                    return;
                }
                
                if (!mc.world.getBlockState(rollingBlockPos).isOf(rollingBlock)) {
                    if (cfDiscrepancy.get()) {
                        info("放置了错误的方块？！"); 
                    }
                    currentState = State.ROLLING_BREAKING_BLOCK;
                    lastActionTime = System.currentTimeMillis();
                    packetMineStarted = false;
                    return;
                }
                
                rollingVillager.getVillagerData().profession().getKey().ifPresent(profession -> {
                    if (profession != VillagerProfession.NONE) {
                        currentState = State.ROLLING_WAITING_FOR_VILLAGER_TRADES;
                        waitingForTradesTicks = 0;
                        triggerInteract();
                    }
                });
            }
            case ROLLING_WAITING_FOR_VILLAGER_TRADES -> {
                waitingForTradesTicks++;
                
                var retryTicks = interactRetry.get();
                if (retryTicks > 0 && waitingForTradesTicks % retryTicks == 0) {
                    if (cfSentRetryInteract.get()) {
                        info("正在发送另一次交互数据包");
                    }
                    triggerInteract();
                }
                
                if (waitingForTradesTicks > 100) {
                    if (cfDiscrepancy.get()) {
                        info("等待交易列表超时，重新开始循环...");
                    }
                    mc.player.closeHandledScreen();
                    currentState = State.ROLLING_BREAKING_BLOCK;
                    lastActionTime = System.currentTimeMillis();
                    packetMineStarted = false;
                }
            }
            default -> {}
        }
    }

    public static class RollingEnchantment implements ISerializable<RollingEnchantment> {
        private Identifier enchantment;
        private int minLevel;
        private int maxCost;
        private boolean enabled;

        public RollingEnchantment(Identifier enchantment, int minLevel, int maxCost, boolean enabled) {
            this.enchantment = enchantment;
            this.minLevel = minLevel;
            this.maxCost = maxCost;
            this.enabled = enabled;
        }

        public RollingEnchantment() {
            enchantment = Identifier.of("minecraft", "protection");
            minLevel = 0;
            maxCost = 0;
            enabled = false;
        }

        @Override
        public NbtCompound toTag() {
            NbtCompound tag = new NbtCompound();
            tag.putString("enchantment", enchantment.toString());
            tag.putInt("minLevel", minLevel);
            tag.putInt("maxCost", maxCost);
            tag.putBoolean("enabled", enabled);
            return tag;
        }

        @Override
        public RollingEnchantment fromTag(NbtCompound tag) {
            enchantment = Identifier.tryParse(tag.getString("enchantment", ""));
            minLevel = tag.getInt("minLevel", 1);
            maxCost = tag.getInt("maxCost", 64);
            enabled = tag.getBoolean("enabled", true);
            return this;
        }
    }
}
