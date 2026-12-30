package com.ziyete.jiuwei.item;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.link.ArmorPlates;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * 九尾附魔书：右键直接铭刻到玩家身上（和护甲板机制配套）。
 */
public class UpgradeBookItem extends Item {

    public enum Kind {
        BREATH("呼吸回甲", 1, "脱战 5 秒后自动回充护甲板（每 1 秒回满一格、一格一格补，不消耗背包里的护甲片、也不吃饥饿）；没铭刻的只能用护甲片手动装填"),
        HEAVY("重型护甲", 3, "护甲板 +1 块（最多 6 块）"),
        OXYGEN("氧气瓶", 1, "水下氧气消耗减慢 75%"),
        SWIM("豚游", 1, "水面 / 水下游泳速度提升"),
        BREAKFREE("破甲疾", 1, "打护甲板 / 换弹 / 进食时不再减速"),
        HUNGER("耐饥腹", 1, "饥饿值消耗减少 60%"),
        LASTSTAND("免死符", 1, "免疫一次必死伤害，保留 10 点生命（90 秒冷却）"),
        FERVOR("越战越勇", 1, "30 秒内击杀 3 只敌对生物：立刻回血 + 10 秒持续回血（不消耗饥饿）+ 3 秒加速"),
        QUICKEXIT("速离战", 1, "脱战 2.5 秒即可呼吸回血 / 回甲（默认 5 秒）"),
        QUICKRESCUE("快速救援", 1, "倒地时被救援 / 自救的进度翻倍（右键铭刻在自己身上，不用附在装备上）"),
        QUICKHAND("快手", 1, "换弹 / 拉栓 / 拉弓 / 弩装填的耗时直接减少 95%（装了就是瞬间完成），装护甲板 / 进食速度 +20%（右键铭刻在自己身上）"),
        MAXHEALTH("生命上限", 1, "生命上限 +50%（铭刻后立刻生效；死亡必清除）"),
        QUICKMINING("快速挖掘", 1, "挖掘速度 +80%（原版急迫效果，右键铭刻在自己身上，不用附在工具上）"),
        TACTICAL("战术扩展", 2, "让 TACZ 枪械能装进 Q/E 战术槽：1 级只占一个槽，2 级两个槽都能装"),
        EXTRA_THROW("额外投掷", 32, "每级 +2 投掷容量，单槽上限 2+等级×2，硬封顶 64（旧存档里的 16 级自动抬到 32）"),
        RECYCLE("循环利用", 3, "投掷物用空后自动补：1/2/3 级分别 32/16/8 秒补 1 个，补的类型跟槽里一致"),
        PRECISE_AIM("精确瞄准", 4, "拉弓 / 举枪瞄准时，视野锥内 100 格敌人描边（等级越高范围越大），只有自己看得到");

        public final String display;
        public final int maxLevel;
        public final String desc;

        Kind(String display, int maxLevel, String desc) {
            this.display = display;
            this.maxLevel = maxLevel;
            this.desc = desc;
        }

        /** 语言键：显示名 / 说明（中文原文见 display、desc，英文见 en_us.json） */
        public String nameKey() {
            return "jiuwei.book." + name().toLowerCase(java.util.Locale.ROOT) + ".name";
        }

        public String descKey() {
            return "jiuwei.book." + name().toLowerCase(java.util.Locale.ROOT) + ".desc";
        }
    }

    private final Kind kind;

    public UpgradeBookItem(Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    public Kind getKind() {
        return kind;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (player instanceof ServerPlayer serverPlayer) {
            if (ArmorPlates.applyBook(serverPlayer, kind)) {
                level.playSound(null, player.blockPosition(), SoundEvents.BOOK_PAGE_TURN,
                        SoundSource.PLAYERS, 0.9F, 1.1F);
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
                return InteractionResultHolder.success(stack);
            }
            return InteractionResultHolder.fail(stack);
        }
        return InteractionResultHolder.pass(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(kind.descKey()).withStyle(net.minecraft.ChatFormatting.GRAY));
        tooltip.add(Component.translatable("jiuwei.tip.max_level_mark", kind.maxLevel)
                .withStyle(net.minecraft.ChatFormatting.DARK_PURPLE));
        tooltip.add(Component.translatable("jiuwei.tip.book_obtain")
                .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
    }

    /** 某种铭刻书对应的物品（面板商店买书用） */
    public static Item itemFor(Kind kind) {
        return switch (kind) {
            case BREATH -> JiuweiMod.BOOK_BREATH.get();
            case HEAVY -> JiuweiMod.BOOK_HEAVY.get();
            case OXYGEN -> JiuweiMod.BOOK_OXYGEN.get();
            case SWIM -> JiuweiMod.BOOK_SWIM.get();
            case BREAKFREE -> JiuweiMod.BOOK_BREAKFREE.get();
            case HUNGER -> JiuweiMod.BOOK_HUNGER.get();
            case LASTSTAND -> JiuweiMod.BOOK_LASTSTAND.get();
            case QUICKEXIT -> JiuweiMod.BOOK_QUICKEXIT.get();
            case FERVOR -> JiuweiMod.BOOK_FERVOR.get();
            case QUICKRESCUE -> JiuweiMod.QUICK_RESCUE_BOOK.get();
            case QUICKMINING -> JiuweiMod.QUICK_MINING_BOOK.get();
            case QUICKHAND -> JiuweiMod.BOOK_QUICK_HAND.get();
            case MAXHEALTH -> JiuweiMod.MAX_HEALTH_BOOK.get();
            case TACTICAL -> JiuweiMod.BOOK_TACTICAL.get();
            case EXTRA_THROW -> JiuweiMod.BOOK_EXTRA_THROW.get();
            case RECYCLE -> JiuweiMod.BOOK_RECYCLE.get();
            case PRECISE_AIM -> JiuweiMod.BOOK_PRECISE_AIM.get();
        };
    }

    /** 按枚举名找 Kind（网络包里只传名字） */
    public static Kind byName(String name) {
        if (name == null) {
            return null;
        }
        for (Kind k : Kind.values()) {
            if (k.name().equals(name)) {
                return k;
            }
        }
        return null;
    }

    /** 全部 Kind，供面板商店列目录（按枚举顺序） */
    public static Kind[] all() {
        return Kind.values();
    }
}
