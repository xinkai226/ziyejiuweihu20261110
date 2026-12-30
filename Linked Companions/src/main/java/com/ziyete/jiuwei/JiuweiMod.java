package com.ziyete.jiuwei;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.ziyete.jiuwei.client.JiuweiFoxRenderer;
import com.ziyete.jiuwei.effect.UndyingGraceEffect;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.item.FoxBellItem;
import com.ziyete.jiuwei.worldgen.RadiationChunkGenerator;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.RecordItem;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.SpawnPlacementRegisterEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.slf4j.Logger;
import software.bernie.geckolib.GeckoLib;

/**
 * 九尾（Jiuwei）主类 —— Minecraft 1.20.1 / Forge 47.x / GeckoLib 4.8。
 */
@Mod(JiuweiMod.MODID)
public class JiuweiMod {
    public static final String MODID = "jiuwei";
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MODID);
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MODID);
    public static final DeferredRegister<MobEffect> MOB_EFFECTS =
            DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, MODID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);
    public static final DeferredRegister<net.minecraft.world.item.enchantment.Enchantment> ENCHANTMENTS =
            DeferredRegister.create(ForgeRegistries.ENCHANTMENTS, MODID);
    public static final DeferredRegister<net.minecraft.world.level.block.Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, MODID);
    public static final DeferredRegister<net.minecraft.world.level.block.entity.BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, MODID);
    /** 自定义地形生成器：辐射区维度（jiuwei:radiation_zone） */
    public static final DeferredRegister<Codec<? extends ChunkGenerator>> CHUNK_GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, MODID);

    /** 九尾铁砧：外观同原版铁砧，发光描边、挖不走，右键直接开九尾锻造台面板 */
    public static final RegistryObject<net.minecraft.world.level.block.Block> JIUWEI_ANVIL =
            BLOCKS.register("jiuwei_anvil", com.ziyete.jiuwei.block.JiuweiAnvilBlock::new);
    public static final RegistryObject<Item> JIUWEI_ANVIL_ITEM = ITEMS.register("jiuwei_anvil",
            () -> new net.minecraft.world.item.BlockItem(JIUWEI_ANVIL.get(), new Item.Properties()));
    public static final RegistryObject<net.minecraft.world.level.block.entity.BlockEntityType<
            com.ziyete.jiuwei.block.JiuweiAnvilBlockEntity>> JIUWEI_ANVIL_BE =
            BLOCK_ENTITIES.register("jiuwei_anvil",
                    () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                            .of(com.ziyete.jiuwei.block.JiuweiAnvilBlockEntity::new, JIUWEI_ANVIL.get())
                            .build(null));

    /** 紫色怪物蛋（装饰摆件）：放下后紫夜从旁边出现讲一段 3-2-5 / 杜鹃鸟的旧事，讲完带着紫雾消失 */
    public static final RegistryObject<net.minecraft.world.level.block.Block> PURPLE_MONSTER_EGG =
            BLOCKS.register("purple_monster_egg", com.ziyete.jiuwei.block.PurpleMonsterEggBlock::new);
    public static final RegistryObject<Item> PURPLE_MONSTER_EGG_ITEM = ITEMS.register("purple_monster_egg",
            () -> new com.ziyete.jiuwei.item.PurpleMonsterEggItem(PURPLE_MONSTER_EGG.get(),
                    new Item.Properties().stacksTo(16)));

    /** 红色破损衣服：摊在地面上的一件旧红衣，右键把紫夜请出来，接"红衣学姐"任务线 */
    public static final RegistryObject<net.minecraft.world.level.block.Block> RED_TORN_CLOTHES =
            BLOCKS.register("red_torn_clothes", com.ziyete.jiuwei.block.RedTornClothesBlock::new);
    public static final RegistryObject<Item> RED_TORN_CLOTHES_ITEM = ITEMS.register("red_torn_clothes",
            () -> new com.ziyete.jiuwei.item.RedTornClothesItem(RED_TORN_CLOTHES.get(),
                    new Item.Properties().stacksTo(16)));

    /** 九尾电话亭：一格宽两格高的老式公用电话（后续可选） */
    public static final RegistryObject<net.minecraft.world.level.block.Block> TELEPHONE =
            BLOCKS.register("telephone", com.ziyete.jiuwei.block.TelephoneBlock::new);
    public static final RegistryObject<Item> TELEPHONE_ITEM = ITEMS.register("telephone",
            () -> new net.minecraft.world.item.BlockItem(TELEPHONE.get(), new Item.Properties()));

    /** 九尾话机：一格的简单电话，能挂墙上也能放地上，右键接任务 */
    public static final RegistryObject<net.minecraft.world.level.block.Block> PHONE =
            BLOCKS.register("phone", com.ziyete.jiuwei.block.PhoneBlock::new);
    public static final RegistryObject<Item> PHONE_ITEM = ITEMS.register("phone",
            () -> new com.ziyete.jiuwei.item.PhoneItem(PHONE.get(), new Item.Properties()));

    /** 任务光柱标记：隐形方块 + 方块实体渲染器画绿色光柱，不放信标、不给掉落 */
    public static final RegistryObject<net.minecraft.world.level.block.Block> QUEST_BEAM =
            BLOCKS.register("quest_beam", com.ziyete.jiuwei.block.QuestBeamBlock::new);
    public static final RegistryObject<net.minecraft.world.level.block.entity.BlockEntityType<
            com.ziyete.jiuwei.block.QuestBeamBlockEntity>> QUEST_BEAM_BE =
            BLOCK_ENTITIES.register("quest_beam",
                    () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                            .of(com.ziyete.jiuwei.block.QuestBeamBlockEntity::new, QUEST_BEAM.get())
                            .build(null));

    /** C4：破坏目标任务的三个点位炸药，只能贴着长按 F 两秒点燃，打火石/红石都点不着 */
    public static final RegistryObject<net.minecraft.world.level.block.Block> C4 =
            BLOCKS.register("c4", com.ziyete.jiuwei.block.C4Block::new);
    public static final RegistryObject<Item> C4_ITEM = ITEMS.register("c4",
            () -> new net.minecraft.world.item.BlockItem(C4.get(), new Item.Properties()));

    /** 辐射信标：辐射区入场口，直接复用原版信标模型 + 紫色贴图，紫色光柱由渲染器画 */
    public static final RegistryObject<net.minecraft.world.level.block.Block> RADIATION_BEACON =
            BLOCKS.register("radiation_beacon", com.ziyete.jiuwei.block.RadiationBeaconBlock::new);
    public static final RegistryObject<Item> RADIATION_BEACON_ITEM = ITEMS.register("radiation_beacon",
            () -> new net.minecraft.world.item.BlockItem(RADIATION_BEACON.get(), new Item.Properties()));
    public static final RegistryObject<net.minecraft.world.level.block.entity.BlockEntityType<
            com.ziyete.jiuwei.block.RadiationBeaconBlockEntity>> RADIATION_BEACON_BE =
            BLOCK_ENTITIES.register("radiation_beacon",
                    () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                            .of(com.ziyete.jiuwei.block.RadiationBeaconBlockEntity::new, RADIATION_BEACON.get())
                            .build(null));

    /** 物资箱：军绿 5 分钟刷新、金色 8 分钟刷新，右键直接领走 */
    public static final RegistryObject<net.minecraft.world.level.block.Block> SUPPLY_CRATE =
            BLOCKS.register("supply_crate", () -> new com.ziyete.jiuwei.block.SupplyCrateBlock(false));
    public static final RegistryObject<Item> SUPPLY_CRATE_ITEM = ITEMS.register("supply_crate",
            () -> new net.minecraft.world.item.BlockItem(SUPPLY_CRATE.get(), new Item.Properties()));
    public static final RegistryObject<net.minecraft.world.level.block.Block> SUPPLY_CRATE_GOLD =
            BLOCKS.register("supply_crate_gold", () -> new com.ziyete.jiuwei.block.SupplyCrateBlock(true));
    public static final RegistryObject<Item> SUPPLY_CRATE_GOLD_ITEM = ITEMS.register("supply_crate_gold",
            () -> new net.minecraft.world.item.BlockItem(SUPPLY_CRATE_GOLD.get(), new Item.Properties()));
    public static final RegistryObject<net.minecraft.world.level.block.entity.BlockEntityType<
            com.ziyete.jiuwei.block.SupplyCrateBlockEntity>> SUPPLY_CRATE_BE =
            BLOCK_ENTITIES.register("supply_crate",
                    () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                            .of(com.ziyete.jiuwei.block.SupplyCrateBlockEntity::new,
                                    SUPPLY_CRATE.get(), SUPPLY_CRATE_GOLD.get())
                            .build(null));

    /** 快速救援（最高 1 级）/ 快速换弹（最高 3 级） */
    public static final RegistryObject<net.minecraft.world.item.enchantment.Enchantment> QUICK_RESCUE =
            ENCHANTMENTS.register("quick_rescue",
                    com.ziyete.jiuwei.enchant.QuickRescueEnchantment::new);
    public static final RegistryObject<net.minecraft.world.item.enchantment.Enchantment> QUICK_RELOAD =
            ENCHANTMENTS.register("quick_reload",
                    com.ziyete.jiuwei.enchant.QuickReloadEnchantment::new);
    /** 快速挖掘（最高 1 级，+80% 挖掘速度）/ 熔炼（最高 1 级，挖矿掉熔炼产物） */
    public static final RegistryObject<net.minecraft.world.item.enchantment.Enchantment> QUICK_MINING =
            ENCHANTMENTS.register("quick_mining",
                    com.ziyete.jiuwei.enchant.QuickMiningEnchantment::new);
    public static final RegistryObject<net.minecraft.world.item.enchantment.Enchantment> SMELT =
            ENCHANTMENTS.register("smelt",
                    com.ziyete.jiuwei.enchant.SmeltEnchantment::new);
    public static final RegistryObject<net.minecraft.world.item.enchantment.Enchantment> SALVO =
            ENCHANTMENTS.register("salvo",
                    com.ziyete.jiuwei.enchant.SalvoEnchantment::new);
    /** 爆炸弹药：狙击枪专属，命中炸开榴弹 */
    public static final RegistryObject<net.minecraft.world.item.enchantment.Enchantment> EXPLOSIVE_AMMO =
            ENCHANTMENTS.register("explosive_ammo",
                    com.ziyete.jiuwei.enchant.ExplosiveAmmoEnchantment::new);
    /** 范围破坏：镐/斧/铲 3×3 连锁挖掘 */
    public static final RegistryObject<net.minecraft.world.item.enchantment.Enchantment> AREA_BREAK =
            ENCHANTMENTS.register("area_break",
                    com.ziyete.jiuwei.enchant.AreaBreakEnchantment::new);
    /** 防毒：头盔专属，1~4 级分别给 60/120/180/240 秒防护 */
    public static final RegistryObject<net.minecraft.world.item.enchantment.Enchantment> RAD_GUARD =
            ENCHANTMENTS.register("rad_guard",
                    com.ziyete.jiuwei.enchant.RadGuardEnchantment::new);
    /** 防毒修复：头盔专属，出圈后慢慢把防护池补回来（1 级每 5 秒 +1，2 级每 3 秒 +1） */
    public static final RegistryObject<net.minecraft.world.item.enchantment.Enchantment> RAD_REPAIR =
            ENCHANTMENTS.register("rad_repair",
                    com.ziyete.jiuwei.enchant.RadRepairEnchantment::new);

    /** 九尾狐实体 */
    public static final RegistryObject<EntityType<JiuweiFoxEntity>> JIUWEI_FOX = ENTITY_TYPES.register("jiuwei_fox",
            () -> EntityType.Builder.of(JiuweiFoxEntity::new, MobCategory.CREATURE)
                    .sized(0.9F, 1.75F)
                    .clientTrackingRange(10)
                    .build(new ResourceLocation(MODID, "jiuwei_fox").toString()));

    /** 霜风狼（虹光 044）：第六个伙伴，自研渲染不依赖 GeckoLib 网格 */
    public static final RegistryObject<EntityType<com.ziyete.jiuwei.entity.FrostwolfEntity>> FROSTWOLF =
            ENTITY_TYPES.register("frostwolf",
                    () -> EntityType.Builder.of(com.ziyete.jiuwei.entity.FrostwolfEntity::new, MobCategory.CREATURE)
                            .sized(0.9F, 1.2F)
                            .clientTrackingRange(10)
                            .build(new ResourceLocation(MODID, "frostwolf").toString()));

    /** 回旋冰刃：霜风狼 Q/E 的独立投射物实体（去程 20 格、原路飞回、沿途结算） */
    public static final RegistryObject<EntityType<com.ziyete.jiuwei.entity.FrostBladeEntity>> FROST_BLADE =
            ENTITY_TYPES.register("frost_blade",
                    () -> EntityType.Builder.<com.ziyete.jiuwei.entity.FrostBladeEntity>of(
                                    com.ziyete.jiuwei.entity.FrostBladeEntity::new, MobCategory.MISC)
                            .sized(0.8F, 0.8F)
                            .clientTrackingRange(8)
                            .updateInterval(2)
                            .build(new ResourceLocation(MODID, "frost_blade").toString()));

    /** 召唤蛋（九尾专用：放置即绑定玩家，无需驯服） */
    public static final RegistryObject<Item> JIUWEI_FOX_SPAWN_EGG = ITEMS.register("jiuwei_fox_spawn_egg",
            () -> new com.ziyete.jiuwei.item.JiuweiEggItem(new Item.Properties()));

    /** 紫色蛋图标：只给成就界面当 display.icon 用，不进创造页、没有右键功能 */
    public static final RegistryObject<Item> PURPLE_FOX_EGG = ITEMS.register("purple_fox_egg",
            () -> new Item(new Item.Properties()));

    /** 自爆幻翼：贴到玩家身边引信自爆，先扣护甲板 */
    public static final RegistryObject<EntityType<com.ziyete.jiuwei.entity.SelfBoomPhantom>> SELF_BOOM_PHANTOM =
            ENTITY_TYPES.register("self_boom_phantom",
                    () -> EntityType.Builder.of(com.ziyete.jiuwei.entity.SelfBoomPhantom::new, MobCategory.MONSTER)
                            .sized(0.9F, 0.5F)
                            .clientTrackingRange(10)
                            .build(new ResourceLocation(MODID, "self_boom_phantom").toString()));

    /** 自爆幻翼刷怪蛋（创造模式生物蛋页 + 九尾页都放），颜色直接沿用原版幻翼蛋 */
    public static final RegistryObject<Item> SELF_BOOM_PHANTOM_SPAWN_EGG =
            ITEMS.register("self_boom_phantom_spawn_egg",
                    () -> new net.minecraftforge.common.ForgeSpawnEggItem(SELF_BOOM_PHANTOM,
                            vanillaPhantomEggColor(0), vanillaPhantomEggColor(1), new Item.Properties()));

    /**
     * 读取原版幻翼刷怪蛋的第 layer 个颜色（0 是蛋壳底色，1 是斑点色）。
     * 这样自爆幻翼蛋和原版幻翼蛋长得一模一样；万一读不到就退回原来的紫色。
     */
    public static int vanillaPhantomEggColor(int layer) {
        try {
            Item vanilla = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(
                    new ResourceLocation("minecraft", "phantom_spawn_egg"));
            if (vanilla instanceof net.minecraft.world.item.SpawnEggItem egg) {
                return egg.getColor(layer);
            }
        } catch (Throwable ignored) {
            // 读不到就用兜底色
        }
        return layer == 0 ? 0x2A2140 : 0x8E5BFF;
    }

    /** 狐铃：召唤 / 驯服 / 切换外观 */
    public static final RegistryObject<Item> FOX_BELL = ITEMS.register("fox_bell",
            () -> new FoxBellItem(new Item.Properties()));

    /** 不死图腾药水：粗制的药水 + 不死图腾 酿造 */
    public static final RegistryObject<Item> UNDYING_POTION = ITEMS.register("undying_potion",
            () -> new com.ziyete.jiuwei.item.UndyingPotionItem(new Item.Properties()));

    /** 不死图腾效果：挡一次致命伤 */
    public static final RegistryObject<MobEffect> UNDYING = MOB_EFFECTS.register("undying_grace",
            UndyingGraceEffect::new);

    /** 护甲板：右键装一块 150 点 */
    public static final RegistryObject<Item> ARMOR_PLATE = ITEMS.register("armor_plate",
            () -> new com.ziyete.jiuwei.item.ArmorPlateItem(new Item.Properties().stacksTo(32)));

    /** 铁板：切石机切铁锭得到，护甲板的合成材料 */
    public static final RegistryObject<Item> IRON_PLATE = ITEMS.register("iron_plate",
            () -> new Item(new Item.Properties()));

    /** 附魔书：呼吸护甲 / 重型护甲 / 氧气瓶 / 豚游 */
    public static final RegistryObject<Item> BOOK_BREATH = ITEMS.register("upgrade_book_breath",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.BREATH, new Item.Properties()));
    public static final RegistryObject<Item> BOOK_HEAVY = ITEMS.register("upgrade_book_heavy",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.HEAVY, new Item.Properties()));
    public static final RegistryObject<Item> BOOK_OXYGEN = ITEMS.register("upgrade_book_oxygen",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.OXYGEN, new Item.Properties()));
    public static final RegistryObject<Item> BOOK_SWIM = ITEMS.register("upgrade_book_swim",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.SWIM, new Item.Properties()));
    public static final RegistryObject<Item> BOOK_BREAKFREE = ITEMS.register("upgrade_book_breakfree",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.BREAKFREE, new Item.Properties()));
    public static final RegistryObject<Item> BOOK_HUNGER = ITEMS.register("upgrade_book_hunger",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.HUNGER, new Item.Properties()));
    public static final RegistryObject<Item> BOOK_LASTSTAND = ITEMS.register("upgrade_book_laststand",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.LASTSTAND, new Item.Properties()));
    public static final RegistryObject<Item> BOOK_QUICKEXIT = ITEMS.register("upgrade_book_quickexit",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.QUICKEXIT, new Item.Properties()));
    /** 越战越勇：连杀 3 只敌对生物立刻回血 + 持续回血 + 3 秒加速 */
    public static final RegistryObject<Item> BOOK_FERVOR = ITEMS.register("upgrade_book_fervor",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.FERVOR, new Item.Properties()));

    /** 自救包：倒地时右键自救（一次性） */
    public static final RegistryObject<Item> SELF_RESCUE_KIT = ITEMS.register("self_rescue_kit",
            () -> new com.ziyete.jiuwei.item.SelfRescueKitItem(new Item.Properties().stacksTo(8)));

    /** 抗辐射药剂：吃下去给防护池 +60 秒，封顶 300；可随时吃、吃得快、堆叠 64 */
    public static final RegistryObject<Item> RAD_PILL = ITEMS.register("rad_pill",
            () -> new com.ziyete.jiuwei.item.RadPillItem(new Item.Properties().stacksTo(64)
                    .food(new net.minecraft.world.food.FoodProperties.Builder()
                            .nutrition(0).saturationMod(0.0F).alwaysEat().fast().build())));

    /** 快速救援铭刻书 / 快速换弹附魔书（TACZ 枪、弓、弩） */
    public static final RegistryObject<Item> QUICK_RESCUE_BOOK = ITEMS.register("quick_rescue_book",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.QUICKRESCUE, new Item.Properties()));
    public static final RegistryObject<Item> QUICK_RELOAD_BOOK = ITEMS.register("quick_reload_book",
            () -> new com.ziyete.jiuwei.item.QuickBookItem(
                    com.ziyete.jiuwei.item.QuickBookItem.Kind.RELOAD, new Item.Properties()));
    /** 快速挖掘铭刻书；熔炼 / 齐射 / 爆炸弹药改成原版附魔书（走附魔台 + 原版铁砧，不再单独注册物品） */
    /** 生命上限铭刻书：生命上限 +50%（死亡必清除） */
    public static final RegistryObject<Item> MAX_HEALTH_BOOK = ITEMS.register("max_health_book",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.MAXHEALTH, new Item.Properties()));

    /** 快手铭刻书：换弹 / 拉弓 / 装护甲板 / 进食 全部 +20% */
    public static final RegistryObject<Item> BOOK_QUICK_HAND = ITEMS.register("quick_hand_book",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.QUICKHAND, new Item.Properties()));

    public static final RegistryObject<Item> QUICK_MINING_BOOK = ITEMS.register("quick_mining_book",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.QUICKMINING, new Item.Properties()));

    // ---------------------------------------------------------------- 0.6.76 战术四件铭刻书
    /** 战术扩展：让 TACZ 枪械进 Q/E 战术槽（1 级占一槽 / 2 级两槽） */
    public static final RegistryObject<Item> BOOK_TACTICAL = ITEMS.register("book_tactical_expand",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.TACTICAL, new Item.Properties()));
    /** 额外投掷：每级 +2 投掷容量，上限 32 级、单槽封顶 64 */
    public static final RegistryObject<Item> BOOK_EXTRA_THROW = ITEMS.register("book_extra_throw",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.EXTRA_THROW, new Item.Properties()));
    /** 循环利用：投掷物自动补（32 / 16 / 8 秒 1 个） */
    public static final RegistryObject<Item> BOOK_RECYCLE = ITEMS.register("book_recycle",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.RECYCLE, new Item.Properties()));
    /** 精确瞄准：瞄准时视野锥内敌人描边 */
    public static final RegistryObject<Item> BOOK_PRECISE_AIM = ITEMS.register("book_precise_aim",
            () -> new com.ziyete.jiuwei.item.UpgradeBookItem(
                    com.ziyete.jiuwei.item.UpgradeBookItem.Kind.PRECISE_AIM, new Item.Properties()));

    /** 便携氧气瓶：右键 1.2 秒回满氧气，100 耐久每次 -20（正好 5 次） */
    public static final RegistryObject<Item> OXYGEN_BOTTLE = ITEMS.register("oxygen_bottle",
            () -> new com.ziyete.jiuwei.item.OxygenBottleItem(
                    new Item.Properties().stacksTo(1).durability(100)));

    /** 绿色信号枪：右键长按 2 秒消耗一支，己方全员复活（只商人卖、九尾不卖、不限量） */
    public static final RegistryObject<Item> GREEN_FLARE = ITEMS.register("green_flare",
            () -> new com.ziyete.jiuwei.item.GreenFlareItem(new Item.Properties().stacksTo(16)));

    /**
     * 老存档兼容占位：0.3.36 及以前发出去过这三本自研附魔书，
     * 现在功能已改为原版附魔书，这里只保留物品 id 让旧存档里的旧物品别变成空 ID 被抹掉。
     * 不再进创造页、不进商店、不进附魔随机池，右键无任何效果 —— 见着直接丢。
     */
    public static final RegistryObject<Item> SMELT_BOOK = ITEMS.register("smelt_book",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> SALVO_BOOK = ITEMS.register("salvo_book",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> EXPLOSIVE_AMMO_BOOK = ITEMS.register("explosive_ammo_book",
            () -> new Item(new Item.Properties()));

    /** 造一本原版附魔书（带指定附魔），给商店 / 创造页 / 附魔台随机池用 */
    public static ItemStack enchantBook(net.minecraft.world.item.enchantment.Enchantment enchantment, int level) {
        ItemStack stack = new ItemStack(net.minecraft.world.item.Items.ENCHANTED_BOOK);
        net.minecraft.world.item.EnchantedBookItem.addEnchantment(stack,
                new net.minecraft.world.item.enchantment.EnchantmentInstance(enchantment, level));
        return stack;
    }

    /**
     * 造一顶防毒头盔成品（跟补给兵 / 九尾狐卖的是同一份配置，只是不收钱）。
     * 普通 = 铁头盔 + 防毒 II + 保护 II；高级 = 钻石头盔 + 防毒 IV + 保护 IV + 耐久 III。
     * 附魔完调一次 primeHelmet，蓝条的时长上限才会写进 NBT。
     */
    public static ItemStack radGuardHelmet(boolean advanced) {
        ItemStack helmet = new ItemStack(advanced
                ? net.minecraft.world.item.Items.DIAMOND_HELMET
                : net.minecraft.world.item.Items.IRON_HELMET);
        helmet.enchant(RAD_GUARD.get(), advanced ? 4 : 2);
        helmet.enchant(net.minecraft.world.item.enchantment.Enchantments.ALL_DAMAGE_PROTECTION,
                advanced ? 4 : 2);
        if (advanced) {
            helmet.enchant(net.minecraft.world.item.enchantment.Enchantments.UNBREAKING, 3);
        }
        com.ziyete.jiuwei.worldgen.RadiationProtection.primeHelmet(helmet);
        return helmet;
    }

    /** 唱片：放进唱片机播放 C.R.E.A.M. (COD Remix)，3 分 25 秒 ≈ 4100 tick */
    public static final RegistryObject<Item> MUSIC_DISC_CREAM = ITEMS.register("music_disc_cream",
            () -> new RecordItem(0, JiuweiSounds.MUSIC_DISC_CREAM.get(),
                    new Item.Properties().stacksTo(1).rarity(Rarity.RARE), 4100));

    /** 麻痹效果：冰弹爆炸命中后减速 + 削弱攻击 */
    public static final RegistryObject<MobEffect> PARALYSIS = MOB_EFFECTS.register("paralysis",
            com.ziyete.jiuwei.effect.ParalysisEffect::new);

    /** 冰弹投射物 */
    public static final RegistryObject<EntityType<com.ziyete.jiuwei.entity.IceShardEntity>> ICE_SHARD =
            ENTITY_TYPES.register("ice_shard",
                    () -> EntityType.Builder.<com.ziyete.jiuwei.entity.IceShardEntity>of(
                                    com.ziyete.jiuwei.entity.IceShardEntity::new, MobCategory.MISC)
                            .sized(0.25F, 0.25F)
                            .clientTrackingRange(6)
                            .updateInterval(10)
                            .build(new ResourceLocation(MODID, "ice_shard").toString()));

    /** 禁毒贴纸：3 格宽 × 2 格高的墙贴（实体本身按 HangingEntity 的尺寸算包围盒） */
    public static final RegistryObject<EntityType<com.ziyete.jiuwei.entity.PosterEntity>> POSTER =
            ENTITY_TYPES.register("poster",
                    () -> EntityType.Builder.<com.ziyete.jiuwei.entity.PosterEntity>of(
                                    com.ziyete.jiuwei.entity.PosterEntity::new, MobCategory.MISC)
                            .sized(3.0F, 2.0F)
                            .clientTrackingRange(10)
                            .updateInterval(20)
                            .build(new ResourceLocation(MODID, "poster").toString()));

    /** 据点光柱（隐形实体，客户端画信标式的光柱） */
    public static final RegistryObject<EntityType<com.ziyete.jiuwei.entity.CaptureBeacon>> CAPTURE_BEACON =
            ENTITY_TYPES.register("capture_beacon",
                    () -> EntityType.Builder.<com.ziyete.jiuwei.entity.CaptureBeacon>of(
                                    com.ziyete.jiuwei.entity.CaptureBeacon::new, MobCategory.MISC)
                            .sized(0.5F, 0.5F)
                            .clientTrackingRange(48)
                            .updateInterval(200)
                            .noSummon()
                            .build(new ResourceLocation(MODID, "capture_beacon").toString()));

    public static final RegistryObject<Item> POSTER_ITEM = ITEMS.register("poster",
            () -> new com.ziyete.jiuwei.item.PosterItem(new Item.Properties().stacksTo(16)));

    // ==== 桃木二件套：桃木剑 / 符纸（桃木板直接用原版樱花木板） ====

    /** 桃木剑：左键 200 近战，右键蓄力 1 秒丢出（250~500），支持忠诚附魔，耐久 120 */
    public static final RegistryObject<Item> PEACH_SWORD = ITEMS.register("peach_sword",
            () -> new com.ziyete.jiuwei.item.PeachWoodSwordItem());

    /** 符纸：远程投掷，半径 4 格符文火（300 中心 / 100 边缘），一格最多 9 张 */
    public static final RegistryObject<Item> TALISMAN = ITEMS.register("talisman",
            () -> new com.ziyete.jiuwei.item.TalismanItem(new Item.Properties().stacksTo(9)));

    /** 桃木剑投掷物 */
    public static final RegistryObject<EntityType<com.ziyete.jiuwei.entity.PeachSwordEntity>> PEACH_SWORD_ENTITY =
            ENTITY_TYPES.register("peach_sword",
                    () -> EntityType.Builder.<com.ziyete.jiuwei.entity.PeachSwordEntity>of(
                                    com.ziyete.jiuwei.entity.PeachSwordEntity::new, MobCategory.MISC)
                            .sized(0.5F, 0.5F)
                            .clientTrackingRange(6)
                            .updateInterval(10)
                            .build(new ResourceLocation(MODID, "peach_sword").toString()));

    /** 符纸投掷物 */
    public static final RegistryObject<EntityType<com.ziyete.jiuwei.entity.TalismanEntity>> TALISMAN_ENTITY =
            ENTITY_TYPES.register("talisman",
                    () -> EntityType.Builder.<com.ziyete.jiuwei.entity.TalismanEntity>of(
                                    com.ziyete.jiuwei.entity.TalismanEntity::new, MobCategory.MISC)
                            .sized(0.35F, 0.35F)
                            .clientTrackingRange(6)
                            .updateInterval(10)
                            .build(new ResourceLocation(MODID, "talisman").toString()));

    public static final RegistryObject<CreativeModeTab> JIUWEI_TAB = CREATIVE_MODE_TABS.register("jiuwei_tab",
            () -> CreativeModeTab.builder()
                    .title(net.minecraft.network.chat.Component.translatable("itemGroup.jiuwei.jiuwei_tab"))
                    .withTabsBefore(CreativeModeTabs.SPAWN_EGGS)
                    .icon(() -> FOX_BELL.get().getDefaultInstance())
                    .displayItems((params, output) -> {
                        output.accept(FOX_BELL.get());
                        output.accept(PHONE_ITEM.get());
                        output.accept(C4_ITEM.get());
                        output.accept(JIUWEI_FOX_SPAWN_EGG.get());
                        output.accept(UNDYING_POTION.get());
                        output.accept(ARMOR_PLATE.get());
                        output.accept(IRON_PLATE.get());
                        output.accept(BOOK_BREATH.get());
                        output.accept(BOOK_HEAVY.get());
                        output.accept(BOOK_OXYGEN.get());
                        output.accept(BOOK_SWIM.get());
                        output.accept(BOOK_BREAKFREE.get());
                        output.accept(BOOK_HUNGER.get());
                        output.accept(BOOK_LASTSTAND.get());
                        output.accept(BOOK_QUICKEXIT.get());
                        output.accept(BOOK_FERVOR.get());
                        output.accept(MUSIC_DISC_CREAM.get());
                        // 0.3.4 / 0.3.5 新增的东西补进本页，之前漏掉了
                        output.accept(SELF_RESCUE_KIT.get());
                        output.accept(RAD_PILL.get());
                        output.accept(QUICK_RESCUE_BOOK.get());
                        // 「快速换弹」已并入快手，不再单独出现在创造栏（旧物品仍注册，存档不会坏）
                        output.accept(QUICK_MINING_BOOK.get());
                        output.accept(BOOK_QUICK_HAND.get());
                        output.accept(MAX_HEALTH_BOOK.get());
                        // 熔炼 / 齐射 / 爆炸弹药：原版附魔书，附魔台能刷、原版铁砧能贴
                        output.accept(enchantBook(SMELT.get(), 1));
                        output.accept(enchantBook(SALVO.get(), 1));
                        output.accept(enchantBook(EXPLOSIVE_AMMO.get(), 1));
                        output.accept(enchantBook(AREA_BREAK.get(), 1));
                        output.accept(JIUWEI_ANVIL_ITEM.get());
                        output.accept(POSTER_ITEM.get());
                        output.accept(PURPLE_MONSTER_EGG_ITEM.get());
        output.accept(RED_TORN_CLOTHES_ITEM.get());
                        output.accept(PEACH_SWORD.get());
                        output.accept(TALISMAN.get());
                        output.accept(SELF_BOOM_PHANTOM_SPAWN_EGG.get());
                        output.accept(RADIATION_BEACON_ITEM.get());
                        output.accept(SUPPLY_CRATE_ITEM.get());
                        output.accept(SUPPLY_CRATE_GOLD_ITEM.get());
                        // 防毒 / 防毒修复：四个等级 + 两个修复等级都摆出来（创造模式直接拿书去试）
                        output.accept(enchantBook(RAD_GUARD.get(), 1));
                        output.accept(enchantBook(RAD_GUARD.get(), 2));
                        output.accept(enchantBook(RAD_GUARD.get(), 3));
                        output.accept(enchantBook(RAD_GUARD.get(), 4));
                        output.accept(enchantBook(RAD_REPAIR.get(), 1));
                        output.accept(enchantBook(RAD_REPAIR.get(), 2));
                        // 两档防毒头盔成品（跟商店卖的是同一份配方）
                        output.accept(radGuardHelmet(false));
                        output.accept(radGuardHelmet(true));
                    })
                    .build());

    public JiuweiMod(FMLJavaModLoadingContext context) {
        IEventBus modEventBus = context.getModEventBus();

        GeckoLib.initialize();

        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(this::addCreative);
        modEventBus.addListener(this::registerAttributes);
        modEventBus.addListener(this::registerSpawnPlacements);

        ITEMS.register(modEventBus);
        BLOCKS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);
        ENTITY_TYPES.register(modEventBus);
        MOB_EFFECTS.register(modEventBus);
        ENCHANTMENTS.register(modEventBus);
        JiuweiSounds.SOUNDS.register(modEventBus);
        CREATIVE_MODE_TABS.register(modEventBus);
        CHUNK_GENERATORS.register(modEventBus);
        CHUNK_GENERATORS.register("radiation_zone", () -> RadiationChunkGenerator.CODEC);

        MinecraftForge.EVENT_BUS.register(this);
        // 桃木剑：近战 200 对"免疫型"怪物的真伤兜底
        MinecraftForge.EVENT_BUS.addListener(com.ziyete.jiuwei.item.PeachSwordCombat::onAttack);
        // 实机自测（只在 -Djiuwei.selftest=peach 时真正干活）
        MinecraftForge.EVENT_BUS.addListener(PeachSelfTest::onServerTick);

        context.registerConfig(ModConfig.Type.COMMON, Config.SPEC);

        // 连杀模组的配置预设守卫：重装/重置它的 config 后，下次启动自动把
        // [damage] 伤害倍数和炮艇视距这些项写回去（幂等，已有值等于目标就不动）
        com.ziyete.jiuwei.compat.KillstreakPreset.applyOnLaunch();
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(com.ziyete.jiuwei.network.JiuweiNetwork::register);
        // 齐射：接管 tacz 开火事件（没装 tacz 就静默跳过）
        event.enqueueWork(com.ziyete.jiuwei.item.RpgSalvo::init);
        // 枪械打机制怪：升级过的枪能打穿免伤
        event.enqueueWork(com.ziyete.jiuwei.item.GunSpecialDamage::init);
        // 爆炸弹药：狙击枪命中炸榴弹
        event.enqueueWork(com.ziyete.jiuwei.item.ExplosiveAmmo::init);
        // 队伍：tacz 枪械命中前先把"打自己人"的那一发归零
        event.enqueueWork(com.ziyete.jiuwei.event.SquadEvents::initGunHook);
        // 对话 AI 配置：首次运行生成 config/jiuwei-ai.properties
        com.ziyete.jiuwei.dialogue.AiConfig.load();
        // 每天早晨曲子：首次运行生成 config/jiuwei-day-music.properties
        com.ziyete.jiuwei.event.DayMusic.load();
        // 紧急撤离：首次运行生成 config/jiuwei-evac.properties
        com.ziyete.jiuwei.economy.Evac.load();
        // 话痨档位：config/jiuwei-chat.properties（默认话痨）
        com.ziyete.jiuwei.dialogue.TalkRate.load();
        // 再跑一遍预设守卫：这一次是在它配置已经加载完之后，
        // 保证文件里的值对齐（构造期那次是为了在它读配置之前就写好）
        event.enqueueWork(com.ziyete.jiuwei.compat.KillstreakPreset::applyOnLaunch);
        LOGGER.info("九尾模组 common setup 完成（链接形态 / 技能网络已注册）");
    }

    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(JIUWEI_FOX_SPAWN_EGG);
            event.accept(FOX_BELL);
            event.accept(UNDYING_POTION);
            event.accept(BOOK_BREATH);
            event.accept(BOOK_HEAVY);
            event.accept(BOOK_OXYGEN);
            event.accept(BOOK_SWIM);
            event.accept(BOOK_BREAKFREE);
            event.accept(BOOK_HUNGER);
            event.accept(BOOK_LASTSTAND);
            event.accept(BOOK_QUICKEXIT);
            event.accept(IRON_PLATE);
            event.accept(ARMOR_PLATE);
            event.accept(SELF_RESCUE_KIT);
            event.accept(RAD_PILL);
            event.accept(QUICK_RESCUE_BOOK);
            event.accept(QUICK_MINING_BOOK);
            event.accept(BOOK_QUICK_HAND);
            event.accept(MAX_HEALTH_BOOK);
            event.accept(enchantBook(SMELT.get(), 1));
            event.accept(enchantBook(SALVO.get(), 1));
            event.accept(enchantBook(EXPLOSIVE_AMMO.get(), 1));
            event.accept(enchantBook(AREA_BREAK.get(), 1));
            event.accept(PURPLE_MONSTER_EGG_ITEM);
            event.accept(RED_TORN_CLOTHES_ITEM);
            event.accept(TELEPHONE_ITEM);
            event.accept(SELF_BOOM_PHANTOM_SPAWN_EGG);
        }
    }

    private void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(JIUWEI_FOX.get(), JiuweiFoxEntity.createAttributes().build());
        event.put(SELF_BOOM_PHANTOM.get(), com.ziyete.jiuwei.entity.SelfBoomPhantom.createAttributes().build());
        event.put(FROSTWOLF.get(), com.ziyete.jiuwei.entity.FrostwolfEntity.createAttributes().build());
    }

    private void registerSpawnPlacements(SpawnPlacementRegisterEvent event) {
        // 九尾不自然生成，只靠召唤蛋 / 狐铃
        event.register(JIUWEI_FOX.get(), SpawnPlacements.Type.ON_GROUND,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                (type, level, spawnType, pos, random) -> false,
                SpawnPlacementRegisterEvent.Operation.REPLACE);
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        JiuweiFoxEntity.invalidateGiftPool();
        LOGGER.info("九尾模组服务端启动，早晨赠礼池已刷新（含全部模组物品）");
    }

    @Mod.EventBusSubscriber(modid = MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ClientModEvents {
        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            LOGGER.info("九尾模组客户端 setup，玩家: {}", Minecraft.getInstance().getUser().getName());
            if ("anvil".equals(System.getProperty("jiuwei.selftest"))) {
                event.enqueueWork(com.ziyete.jiuwei.client.AnvilSelfTest::install);
                LOGGER.info("[自测] 锻造台自测已装上（-Djiuwei.selftest=anvil）");
            }
            event.enqueueWork(com.ziyete.jiuwei.client.JiuweiScreenGuard::logLoadedSuspects);
            // 老存档 options.txt 里还存着 Q / E 的旧键位，这里迁移成 Z / G（Q 是原版丢弃、E 是原版背包）
            event.enqueueWork(com.ziyete.jiuwei.client.JiuweiKeys::migrateLegacyKeys);
            // 网络层开界面的桥：界面类只在客户端加载，服务端拿到 NONE
            com.ziyete.jiuwei.network.ClientUiBridge.install(new com.ziyete.jiuwei.client.ForgeClientBridge());
        }

        /** 头盔图标上叠一条防毒时长蓝条（护甲耐久条上面一格） */
        @SubscribeEvent
        public static void registerItemDecorations(
                net.minecraftforge.client.event.RegisterItemDecorationsEvent event) {
            com.ziyete.jiuwei.client.RadHelmDecorator dec =
                    com.ziyete.jiuwei.client.RadHelmDecorator.INSTANCE;
            for (net.minecraft.world.item.Item helm : new net.minecraft.world.item.Item[]{
                    net.minecraft.world.item.Items.LEATHER_HELMET,
                    net.minecraft.world.item.Items.CHAINMAIL_HELMET,
                    net.minecraft.world.item.Items.IRON_HELMET,
                    net.minecraft.world.item.Items.GOLDEN_HELMET,
                    net.minecraft.world.item.Items.DIAMOND_HELMET,
                    net.minecraft.world.item.Items.NETHERITE_HELMET,
                    net.minecraft.world.item.Items.TURTLE_HELMET}) {
                event.register(helm, dec);
            }
        }

        @SubscribeEvent
        public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(JIUWEI_FOX.get(), JiuweiFoxRenderer::new);
            event.registerEntityRenderer(FROSTWOLF.get(),
                    com.ziyete.jiuwei.client.FrostwolfGeoRenderer::new);
            event.registerEntityRenderer(FROST_BLADE.get(),
                    com.ziyete.jiuwei.client.FrostBladeRenderer::new);
            event.registerEntityRenderer(ICE_SHARD.get(),
                    com.ziyete.jiuwei.client.IceShardRenderer::new);
            event.registerEntityRenderer(POSTER.get(),
                    com.ziyete.jiuwei.client.PosterRenderer::new);
            // 自爆幻翼直接借用原版幻翼的模型与贴图
            event.registerEntityRenderer(SELF_BOOM_PHANTOM.get(),
                    net.minecraft.client.renderer.entity.PhantomRenderer::new);
            // 桃木剑 / 符纸：原版投掷物渲染（物品图标旋转飞行）
            event.registerEntityRenderer(PEACH_SWORD_ENTITY.get(),
                    ctx -> new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(ctx));
            event.registerEntityRenderer(TALISMAN_ENTITY.get(),
                    ctx -> new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(ctx));
        }

        @SubscribeEvent
        public static void registerKeys(net.minecraftforge.client.event.RegisterKeyMappingsEvent event) {
            com.ziyete.jiuwei.client.JiuweiKeys.register(event);
        }
    }
}


