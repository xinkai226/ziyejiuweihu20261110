package com.ziyete.jiuwei;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 模组配置。保留 MDK 示例字段，后续九尾的模型开关、渲染参数会加在这里。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public class Config {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    private static final ForgeConfigSpec.BooleanValue LOG_DIRT_BLOCK = BUILDER
            .comment("是否在 common setup 时输出泥土方块的注册名")
            .define("logDirtBlock", true);

    private static final ForgeConfigSpec.IntValue MAGIC_NUMBER = BUILDER
            .comment("一个示例整数")
            .defineInRange("magicNumber", 42, 0, Integer.MAX_VALUE);

    public static final ForgeConfigSpec.ConfigValue<String> MAGIC_NUMBER_INTRODUCTION = BUILDER
            .comment("示例提示文本")
            .define("magicNumberIntroduction", "The magic number is... ");

    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> ITEM_STRINGS = BUILDER
            .comment("启动时输出的物品列表，用于调试")
            .defineListAllowEmpty("items", List.of("minecraft:iron_ingot"), Config::validateItemName);

    static final ForgeConfigSpec SPEC = BUILDER.build();

    /** 铭刻常驻 HUD（一行 6 格 + +N） */
    private static final ForgeConfigSpec.BooleanValue MARKS_HUD = BUILDER
            .comment("在屏幕上常驻一行铭刻图标（6 格 + 剩余数角标）；关掉就只在面板里看")
            .define("marksHud", true);

    /** 铭刻 HUD 是否跟随旅行地图小地图的位置（默认关：固定在右下角） */
    private static final ForgeConfigSpec.BooleanValue MARKS_HUD_FOLLOW_MAP = BUILDER
            .comment("打开后铭刻 HUD 贴旅行地图小地图正下方；关掉固定在屏幕右下角、快捷栏正上方")
            .define("marksHudFollowJourneyMap", false);

    /** GUI 缩放 1 时自动放大，避免 16px 图标糊成块 */
    private static final ForgeConfigSpec.BooleanValue MARKS_HUD_SCALE_GUARD = BUILDER
            .comment("GUI 缩放 = 1 时把铭刻 HUD 图标放大到 24px（默认 16px）")
            .define("marksHudScaleGuard", true);

    /** 背包右侧效果列表：单列竖向滚动 + 追加模组 BUFF */
    private static final ForgeConfigSpec.BooleanValue INVENTORY_EFFECTS_SCROLL = BUILDER
            .comment("背包右侧效果列表改成单列竖向滚动，并追加九尾自己的 BUFF（冷冻值 / 辐射防护 / 侵蚀中 / 冰雪加速 / 滑铲）")
            .define("inventoryEffectsScroll", true);

    public static boolean marksHud = true;
    public static boolean marksHudFollowJourneyMap = false;
    public static boolean marksHudScaleGuard = true;
    public static boolean inventoryEffectsScroll = true;

    /** Q/E 战术槽常驻 HUD 开关 */
    private static final ForgeConfigSpec.BooleanValue TACTICAL_HUD = BUILDER
            .comment("屏幕右下常驻两格 Q/E 战术槽（空槽画成半透明格，一直显示）")
            .define("tacticalHud", true);

    /** 右缘距屏幕右边的 GUI 像素，默认 98（0.6.79 起按玩家标注位上移一档） */
    private static final ForgeConfigSpec.IntValue TACTICAL_HUD_X = BUILDER
            .comment("Q/E 槽 HUD 的横向偏移（离屏幕右缘的 GUI 像素），拖动后自动写回")
            .defineInRange("tacticalHudX", 98, 0, 2000);

    /** 底边距屏幕下边的 GUI 像素，默认 74（0.6.79 起上移，压到效果/铭刻那一行的高度） */
    private static final ForgeConfigSpec.IntValue TACTICAL_HUD_Y = BUILDER
            .comment("Q/E 槽 HUD 的纵向偏移（离屏幕下缘的 GUI 像素），拖动后自动写回")
            .defineInRange("tacticalHudY", 74, 0, 2000);

    public static boolean tacticalHud = true;
    public static int tacticalHudX = 98;
    public static int tacticalHudY = 74;

    /** 0.6.87：屏幕左上角一行模组名（跟随游戏语言：中文「链接伙伴」/ 英文「Linked Companions」） */
    private static final ForgeConfigSpec.BooleanValue HUD_MOD_NAME = BUILDER
            .comment("屏幕左上角常驻一行模组名，跟着游戏语言变（中文=链接伙伴，英文=Linked Companions）")
            .define("hudModName", true);

    public static boolean hudModName = true;

    /** 0.6.78 及更早的旧默认锚点：老 config 里存的这对值要在 0.6.79 迁移到新位置 */
    private static final int TACTICAL_HUD_OLD_X = 84;
    private static final int TACTICAL_HUD_OLD_Y = 24;

    public static boolean logDirtBlock;
    public static int magicNumber;
    public static String magicNumberIntroduction;
    public static Set<Item> items;

    private static boolean validateItemName(final Object obj) {
        return obj instanceof final String itemName
                && ForgeRegistries.ITEMS.containsKey(new ResourceLocation(itemName));
    }

    @SubscribeEvent
    static void onLoad(final ModConfigEvent event) {
        logDirtBlock = LOG_DIRT_BLOCK.get();
        magicNumber = MAGIC_NUMBER.get();
        magicNumberIntroduction = MAGIC_NUMBER_INTRODUCTION.get();
        items = ITEM_STRINGS.get().stream()
                .map(name -> ForgeRegistries.ITEMS.getValue(new ResourceLocation(name)))
                .collect(Collectors.toSet());
        try {
            marksHud = MARKS_HUD.get();
            marksHudFollowJourneyMap = MARKS_HUD_FOLLOW_MAP.get();
            marksHudScaleGuard = MARKS_HUD_SCALE_GUARD.get();
            inventoryEffectsScroll = INVENTORY_EFFECTS_SCROLL.get();
            tacticalHud = TACTICAL_HUD.get();
            hudModName = HUD_MOD_NAME.get();
            int hudX = TACTICAL_HUD_X.get();
            int hudY = TACTICAL_HUD_Y.get();
            // 0.6.79：默认锚点从 84/24 提到 98/74。老玩家 config 里存的就是那对旧默认值，
            // 不做迁移等于改了没用；只迁"恰好等于旧默认"这一对，玩家自己拖过的值一律保留。
            if (hudX == TACTICAL_HUD_OLD_X && hudY == TACTICAL_HUD_OLD_Y) {
                hudX = (Integer) TACTICAL_HUD_X.getDefault();
                hudY = (Integer) TACTICAL_HUD_Y.getDefault();
                try {
                    TACTICAL_HUD_X.set(hudX);
                    TACTICAL_HUD_Y.set(hudY);
                    SPEC.save();
                } catch (Exception ignored) {
                    // 配置只读或还在加载时写不回去：本次仍按新位置画，下次进游戏再落盘
                }
            }
            tacticalHudX = hudX;
            tacticalHudY = hudY;
        } catch (Exception ignored) {
            // 客户端配置还没加载：保持默认值
        }
    }
}
