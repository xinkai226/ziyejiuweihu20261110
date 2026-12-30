package com.ziyete.jiuwei.event;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.JiuweiSounds;
import com.ziyete.jiuwei.block.JiuweiAnvilBlockEntity;
import com.ziyete.jiuwei.block.JiuweiAnvilSpawner;
import com.ziyete.jiuwei.block.JiuweiAnvilSpawner.Placed;
import com.ziyete.jiuwei.dialogue.AnimalChatter;
import com.ziyete.jiuwei.dialogue.BiomeFlavor;
import com.ziyete.jiuwei.dialogue.KillStreak;
import com.ziyete.jiuwei.dialogue.TalkRate;
import com.ziyete.jiuwei.economy.Shop;
import com.ziyete.jiuwei.economy.Wallet;
import com.ziyete.jiuwei.enchant.ExplosiveAmmoEnchantment;
import com.ziyete.jiuwei.enchant.SalvoEnchantment;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import com.ziyete.jiuwei.entity.SpecialTrader;
import com.ziyete.jiuwei.entity.SupplyTrader;
import com.ziyete.jiuwei.item.ExplosiveAmmo;
import com.ziyete.jiuwei.item.RpgSalvo;
import com.ziyete.jiuwei.item.StarterKit;
import com.ziyete.jiuwei.item.TaczLink;
import com.ziyete.jiuwei.item.TaczShop;
import com.ziyete.jiuwei.item.UpgradeBookItem;
import com.ziyete.jiuwei.item.WeaponUpgrade;
import com.ziyete.jiuwei.item.UpgradeBookItem.Kind;
import com.ziyete.jiuwei.link.ArmorPlates;
import com.ziyete.jiuwei.link.BagStore;
import com.ziyete.jiuwei.link.Downed;
import com.ziyete.jiuwei.link.EggEvent;
import com.ziyete.jiuwei.link.EggRestock;
import com.ziyete.jiuwei.link.FoxBinding;
import com.ziyete.jiuwei.link.FoxFollow;
import com.ziyete.jiuwei.link.HardcoreRevive;
import com.ziyete.jiuwei.link.HungerFlow;
import com.ziyete.jiuwei.link.LinkState;
import com.ziyete.jiuwei.link.LowHpGuard;
import com.ziyete.jiuwei.link.SpawnChoice;
import com.ziyete.jiuwei.link.Supply;
import com.ziyete.jiuwei.link.TrueDamage;
import com.ziyete.jiuwei.link.WardenShield;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.advancements.Advancement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.TickEvent.Phase;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

@EventBusSubscriber(
   modid = "jiuwei",
   bus = Bus.FORGE
)
public final class JiuweiShopTest {
   private static final Logger LOG = LogUtils.getLogger();
   private static final boolean ENABLED = Boolean.getBoolean("jiuwei.shoptest");
   private static int t;
   private static JiuweiFoxEntity fox;
   private static Mob zombie;
   private static int coinsBeforeHit;
   private static int coinsBeforeKill;

   private JiuweiShopTest() {
   }

   @SubscribeEvent
   public static void onServerTick(TickEvent.ServerTickEvent event) {
      if (ENABLED && event.phase == Phase.END) {
         if (!event.getServer().getPlayerList().getPlayers().isEmpty()) {
            ++JiuweiShopTest.t;
            ServerPlayer p = (ServerPlayer)event.getServer().getPlayerList().getPlayers().get(0);
            ServerLevel level = p.serverLevel();
            switch (JiuweiShopTest.t) {
               case 60: {
                  p.setInvulnerable(true);
                  p.getInventory().clearContent();
                  Wallet.set(p, 5000);
                  int before = countBooks(p);
                  Shop.purchase(p, (byte)3, "FERVOR");
                  LOG.info("[\u5546\u6d4b] \u4e70\u4e66\uff1a\u91d1\u5e01 5000 -> {} \u00b7 \u94ed\u523b\u4e66 {} -> {} \u672c \u00b7 \u5224\u5b9a={}", new Object[]{Wallet.get(p), before, countBooks(p), Wallet.get(p) == 2500 && countBooks(p) == before + 1 ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 110: {
                  Wallet.set(p, 5000);
                  if (fox == null) {
                     fox = FoxBinding.findAnywhere(p);
                  }

                  if (fox != null) {
                     fox.setTarget((LivingEntity)null);
                     fox.getNavigation().stop();
                     fox.setNoAi(true);
                  }

                  JiuweiShopTest.zombie = (Mob)EntityType.ZOMBIE.create(level);
                  if (JiuweiShopTest.zombie == null) {
                     LOG.info("[\u5546\u6d4b] \u50f5\u5c38\u751f\u6210\u5931\u8d25");
                     return;
                  }

                  JiuweiShopTest.zombie.getAttribute(Attributes.MAX_HEALTH).setBaseValue(5000.0D);
                  JiuweiShopTest.zombie.setHealth(5000.0F);
                  JiuweiShopTest.zombie.moveTo(p.getX() + 2.5D, p.getY(), p.getZ(), 0.0F, 0.0F);
                  JiuweiShopTest.zombie.setPersistenceRequired();
                  level.addFreshEntity(JiuweiShopTest.zombie);
                  coinsBeforeHit = Wallet.get(p);
                  JiuweiShopTest.zombie.hurt(p.damageSources().playerAttack(p), 1.0F);
                  int gained = Wallet.get(p) - coinsBeforeHit;
                  boolean hitOk = gained >= 10 && gained % 10 == 0;
                  LOG.info("[\u5546\u6d4b] \u547d\u4e2d\u4e00\u6b21\uff1a\u91d1\u5e01 {} -> {}\uff08+{}\uff0c\u671f\u671b \u2265{} \u4e14\u4e3a {} \u7684\u6574\u6570\u500d\uff09\u00b7 \u50f5\u5c38\u5269 {} \u8840 \u00b7 \u5224\u5b9a={}", new Object[]{coinsBeforeHit, Wallet.get(p), gained, 10, 10, (int)JiuweiShopTest.zombie.getHealth(), hitOk ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 140: {
                  if (JiuweiShopTest.zombie == null || !JiuweiShopTest.zombie.isAlive()) {
                     LOG.info("[\u5546\u6d4b] \u50f5\u5c38\u5df2\u7ecf\u6ca1\u4e86\uff0c\u8df3\u8fc7\u51fb\u6740\u8d4f\u91d1");
                     return;
                  }

                  coinsBeforeKill = Wallet.get(p);
                  float maxHp = JiuweiShopTest.zombie.getMaxHealth();
                  JiuweiShopTest.zombie.setHealth(40.0F);
                  JiuweiShopTest.zombie.hurt(p.damageSources().playerAttack(p), 5000.0F);
                  int gain = Wallet.get(p) - coinsBeforeKill;
                  LOG.info("[\u5546\u6d4b] \u51fb\u6740\u4e00\u53ea {} \u8840\u50f5\u5c38\uff1a\u91d1\u5e01 {} -> {}\uff08+{}\uff0c\u671f\u671b \u547d\u4e2d{} + \u8d4f\u91d1{}\uff09\u00b7 \u5224\u5b9a={}", new Object[]{(int)maxHp, coinsBeforeKill, Wallet.get(p), gain, 10, (int)Math.ceil((double)maxHp), !JiuweiShopTest.zombie.isAlive() && gain >= 10 + (int)Math.ceil((double)maxHp) ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  if (fox != null) {
                     fox.setNoAi(false);
                  }
                  break;
               }
               case 155: {
                  p.setHealth(4.0F);
                  p.getFoodData().setFoodLevel(6);
                  p.setAirSupply(50);
                  ArmorPlates.setCurrent(p, 0);
                  String msg = Supply.run(p);
                  int plateAfter = ArmorPlates.getCurrent(p);
                  boolean untouched = Math.abs(p.getHealth() - 4.0F) < 0.01F && p.getFoodData().getFoodLevel() == 6 && p.getAirSupply() == 50 && plateAfter == 0;
                  LOG.info("[\u5546\u6d4b] \u8865\u7ed9\u4e0d\u78b0\u72b6\u6001\uff1a\u8840 {}\uff08\u5e94 4\uff09\u00b7 \u9965\u997f {}\uff08\u5e94 6\uff09\u00b7 \u6c27\u6c14 {}\uff08\u5e94 50\uff09\u00b7 \u62a4\u7532 {}\uff08\u5e94 0\uff09\u00b7 \u5224\u5b9a={} \u00b7 \u8fd4\u56de\u300c{}\u300d", new Object[]{fmt((double)p.getHealth()), p.getFoodData().getFoodLevel(), p.getAirSupply(), plateAfter, untouched ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7", msg});
                  p.setHealth(p.getMaxHealth());
                  p.getFoodData().setFoodLevel(20);
                  p.setAirSupply(p.getMaxAirSupply());
                  ArmorPlates.refill(p);
                  break;
               }
               case 160: {
                  int free = -1;

                  for(int i = 9; i <= 35; ++i) {
                     if (p.getInventory().getItem(i).isEmpty()) {
                        free = i;
                        break;
                     }
                  }

                  if (free < 0) {
                     LOG.info("[\u5546\u6d4b] \u884c\u56ca\u5b58\u53d6\uff1a\u80cc\u5305\u6ca1\u6709\u7a7a\u4f4d\uff0c\u8df3\u8fc7");
                     return;
                  }

                  p.getInventory().setItem(free, new ItemStack(Items.DIAMOND, 5));
                  int bagsBefore = bagDiamonds(p);
                  int view = free - 9;
                  BagStore.quickStore(p, view, 0);
                  int bagsAfter = bagDiamonds(p);
                  boolean invEmpty = p.getInventory().getItem(free).isEmpty();
                  LOG.info("[\u5546\u6d4b] \u7bb1\u5b50\u5f0f\u5b58\u5165\uff08\u80cc\u5305\u7b2c {} \u683c \u2192 \u884c\u56ca\uff09\uff1a\u884c\u56ca\u94bb\u77f3 {} -> {} \u00b7 \u80cc\u5305\u8be5\u683c\u5df2\u7a7a={} \u00b7 \u5224\u5b9a={}", new Object[]{view, bagsBefore, bagsAfter, invEmpty ? "\u662f" : "\u5426", bagsAfter == bagsBefore + 5 && invEmpty ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});

                  for(int i = 0; i < BagStore.size(p); ++i) {
                     if (((ItemStack)BagStore.load(p).get(i)).is(Items.DIAMOND)) {
                        BagStore.action(p, i, false, 0);
                        return;
                     }
                  }
                  break;
               }
               case 163: {
                  FoodData food = p.getFoodData();
                  food.addExhaustion(4.0F - food.getExhaustionLevel());
                  float mid = food.getExhaustionLevel();
                  HungerFlow.apply(p);
                  float after = food.getExhaustionLevel();
                  boolean ok = Math.abs(after - mid * 0.6F) < 0.02F;
                  LOG.info("[\u5546\u6d4b] \u9965\u997f\u51cf\u901f\uff1aexhaustion {} -> {}\uff08\u76ee\u6807\u7ea6 {}\uff09\u00b7 \u5224\u5b9a={}", new Object[]{fmt((double)mid), fmt((double)after), fmt((double)(mid * 0.6F)), ok ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  food.addExhaustion(-after);
                  break;
               }
               case 170: {
                  fox = FoxBinding.findAnywhere(p);
                  boolean fresh = false;
                  if (fox == null) {
                     fox = (JiuweiFoxEntity)((EntityType)JiuweiMod.JIUWEI_FOX.get()).create(level);
                     if (fox == null) {
                        LOG.info("[\u5546\u6d4b] \u4e5d\u5c3e\u751f\u6210\u5931\u8d25");
                        return;
                     }

                     fox.moveTo(p.getX() + 2.0D, p.getY(), p.getZ(), 0.0F, 0.0F);
                     level.addFreshEntity(fox);
                     fox.tame(p);
                     fresh = true;
                  } else {
                     fox.teleportTo(p.getX() + 2.0D, p.getY(), p.getZ());
                  }

                  LOG.info("[\u5546\u6d4b] \u4e5d\u5c3e\u6765\u6e90={} \u4e3b\u4eba\u662f\u5426\u672c\u4eba={}", fresh ? "\u65b0\u751f\u6210" : "\u5b58\u6863\u5df2\u6709", fox.getOwner() == p ? "\u662f" : "\u5426");
                  fox.teleportTo(p.getX() + 120.0D, p.getY(), p.getZ());
                  LOG.info("[\u5546\u6d4b] \u6536\u7ef3\uff1a\u4e5d\u5c3e\u7529\u5230 {} \u683c\uff08\u4e0a\u9650 100\uff09", fmt((double)fox.distanceTo(p)));
                  break;
               }
               case 200: {
                  double d = fox == null ? 999.0D : (double)fox.distanceTo(p);
                  LOG.info("[\u5546\u6d4b] \u6536\u7ef3\u7ed3\u679c\uff1a\u4e5d\u5c3e\u79bb\u4e3b\u4eba {} \u683c \u00b7 \u5224\u5b9a={}", fmt(d), d <= 100.0D ? "\u901a\u8fc7\uff08\u8d85\u8fc7 100 \u683c\u4f1a\u81ea\u5df1\u56de\u6765\uff09" : "\u4e0d\u901a\u8fc7");
                  break;
               }
               case 220: {
                  if (fox == null) {
                     return;
                  }

                  Downed.enter(p);
                  fox.teleportTo(p.getX() + 30.0D, p.getY(), p.getZ());
                  Mob far = (Mob)EntityType.ZOMBIE.create(level);
                  if (far == null) {
                     return;
                  }

                  far.moveTo(p.getX() + 34.0D, p.getY(), p.getZ(), 0.0F, 0.0F);
                  far.setPersistenceRequired();
                  level.addFreshEntity(far);
                  far.hurt(fox.damageSources().mobAttack(fox), 5000.0F);
                  LOG.info("[\u5546\u6d4b] \u5012\u5730\u53ec\u56de\uff1a\u4e5d\u5c3e\u6253\u6b7b\u602a\u540e\u79bb\u4e3b\u4eba {} \u683c\uff08\u5e94 \u2264 6 \u683c\uff09\u00b7 \u5224\u5b9a={}", fmt(fox == null ? 999.0D : (double)fox.distanceTo(p)), fox != null && (double)fox.distanceTo(p) <= 6.0D ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7");
                  break;
               }
               case 250: {
                  Downed.revive(p, 0.5F);
                  if (fox != null) {
                     fox.teleportTo(p.getX() + 2.0D, p.getY(), p.getZ());
                  }

                  LOG.info("[\u5546\u6d4b] \u5df2\u590d\u6d3b\uff0c\u4e5d\u5c3e\u653e\u56de\u4e3b\u4eba\u8eab\u8fb9 2 \u683c");
                  break;
               }
               case 260: {
                  if (fox == null) {
                     return;
                  }

                  fox.setTarget((LivingEntity)null);
                  fox.getNavigation().stop();
                  fox.setNoGravity(true);
                  fox.teleportTo(p.getX() + 3.0D, p.getY() + 12.0D, p.getZ());
                  LOG.info("[\u5546\u6d4b] \u60ac\u7a7a\u81ea\u67e5\uff1a\u4e5d\u5c3e\u653e\u5230\u4e3b\u4eba\u4e0a\u65b9 12 \u683c\uff0c\u65e0\u76ee\u6807\u3001\u5f3a\u5236\u65e0\u91cd\u529b");
                  break;
               }
               case 270: {
                  boolean sound = JiuweiMod.class != null && JiuweiSounds.PLATE_BREAK.get() != null;
                  LOG.info("[\u5546\u6d4b] \u62a4\u7532\u788e\u88c2\u97f3\u6548\u6ce8\u518c\uff1a{} \u00b7 \u5224\u5b9a={}", sound ? "jiuwei:plate_break" : "\u7a7a", sound ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7");
                  break;
               }
               case 320: {
                  if (fox == null) {
                     LOG.info("[\u5546\u6d4b] \u60ac\u7a7a\u81ea\u67e5\uff1a\u4e5d\u5c3e\u5df2\u4e0d\u5b58\u5728 \u00b7 \u5224\u5b9a=\u8df3\u8fc7");
                     return;
                  }

                  double dy = fox.getY() - p.getY();
                  LOG.info("[\u5546\u6d4b] \u60ac\u7a7a\u81ea\u67e5\u7ed3\u679c\uff1a\u4e5d\u5c3e\u79bb\u5730 {} \u683c \u00b7 \u65e0\u91cd\u529b={} \u00b7 \u843d\u5730={} \u00b7 \u5224\u5b9a={}", new Object[]{fmt(dy), fox.isNoGravity() ? "\u662f" : "\u5426", !fox.onGround() && !(dy <= 2.0D) ? "\u5426" : "\u662f", !fox.onGround() && !(dy <= 2.0D) ? "\u4e0d\u901a\u8fc7" : "\u901a\u8fc7\uff08\u6ca1\u602a\u5c31\u4e0d\u4f1a\u4e00\u76f4\u98d8\u7740\uff09"});
                  break;
               }
               case 340: {
                  if (fox != null) {
                     fox.teleportTo(p.getX() + 2.0D, p.getY(), p.getZ());
                  }

                  LOG.info("[\u5546\u6d4b] \u4e5d\u5c3e\u653e\u56de\u4e3b\u4eba\u8eab\u8fb9");
                  break;
               }
               case 355: {
                  if (fox == null) {
                     LOG.info("[\u5546\u6d4b] \u9ed1\u6697\u5c4f\u853d\uff1a\u4e5d\u5c3e\u4e0d\u5728\uff0c\u8df3\u8fc7");
                     return;
                  }

                  fox.teleportTo(p.getX() + 2.0D, p.getY(), p.getZ());
                  p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 200, 0, false, false, true));
                  WardenShield.tick(p);
                  boolean cleared = !p.hasEffect(MobEffects.DARKNESS);
                  LOG.info("[\u5546\u6d4b] \u9ed1\u6697\u5c4f\u853d\uff08\u4e5d\u5c3e\u5728 2 \u683c\uff09\uff1adarkness {} \u00b7 \u5224\u5b9a={}", cleared ? "\u5df2\u9a71\u6563" : "\u8fd8\u5728", cleared ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7");
                  p.removeEffect(MobEffects.DARKNESS);
                  break;
               }
               case 362: {
                  if (fox == null) {
                     return;
                  }

                  LinkState.setLinked(p, false);
                  fox.teleportTo(p.getX() + 40.0D, p.getY(), p.getZ());
                  p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 200, 0, false, false, true));
                  WardenShield.tick(p);
                  boolean cleared2 = !p.hasEffect(MobEffects.DARKNESS);
                  LOG.info("[\u5546\u6d4b] \u9ed1\u6697\u5c4f\u853d\uff08\u672a\u94fe\u63a5 + \u4e5d\u5c3e 40 \u683c\u5916\uff09\uff1adarkness {} \u00b7 \u5224\u5b9a={}", cleared2 ? "\u5df2\u9a71\u6563" : "\u8fd8\u5728", cleared2 ? "\u901a\u8fc7\uff08\u4e0d\u770b\u8ddd\u79bb\uff0c\u5168\u5c40\u5c4f\u853d\uff09" : "\u4e0d\u901a\u8fc7");
                  p.removeEffect(MobEffects.DARKNESS);
                  break;
               }
               case 366: {
                  if (fox != null) {
                     fox.teleportTo(p.getX() + 2.0D, p.getY(), p.getZ());
                  }

                  LinkState.setLinked(p, true);
                  LOG.info("[\u5546\u6d4b] \u4e5d\u5c3e\u62c9\u56de\u8eab\u8fb9\u3001\u94fe\u63a5\u5df2\u6062\u590d\uff0c\u51c6\u5907\u671d\u5411\u81ea\u67e5");
                  break;
               }
               case 370: {
                  if (fox != null) {
                     fox.setYRot(0.0F);
                     fox.yBodyRot = 0.0F;
                     fox.yHeadRot = 0.0F;
                     fox.setDeltaMovement(0.3D, 0.0D, 0.0D);
                     int calls = 0;
                     boolean ok = false;

                     try {
                        Method m = JiuweiFoxEntity.class.getDeclaredMethod("faceMovement");
                        m.setAccessible(true);

                        for(int i = 0; i < 4 && !ok; ++i) {
                           m.invoke(fox);
                           ++calls;
                           float gap = Math.abs(Mth.wrapDegrees(fox.getYRot() + 90.0F));
                           ok = gap <= 20.0F;
                        }
                     } catch (ReflectiveOperationException var35) {
                        LOG.info("[\u5546\u6d4b] \u671d\u5411\u81ea\u67e5\uff1a\u53cd\u5c04\u8c03\u7528\u5931\u8d25 {}", var35.toString());
                        return;
                     }

                     LOG.info("[\u5546\u6d4b] \u671d\u5411\u81ea\u67e5\uff1a\u8eab\u4f53\u671d\u5317\u3001\u901f\u5ea6\u671d\u4e1c -> {} \u6b21\u7ea0\u504f\u540e yRot={}\uff08\u76ee\u6807 -90\uff09\u00b7 \u5224\u5b9a={}", new Object[]{calls, fmt((double)fox.getYRot()), ok ? "\u901a\u8fc7\uff08\u4e0d\u4f1a\u5012\u7740\u8d70\uff09" : "\u4e0d\u901a\u8fc7"});
                  }
                  break;
               }
               case 372: {
                  ItemStack held = p.getMainHandItem().copy();
                  ItemStack tool = new ItemStack(Items.IRON_PICKAXE);
                  tool.enchant((Enchantment)JiuweiMod.SMELT.get(), 1);
                  tool.enchant((Enchantment)JiuweiMod.QUICK_MINING.get(), 1);
                  p.setItemInHand(InteractionHand.MAIN_HAND, tool);
                  BlockPos orePos = p.blockPosition().relative(Direction.NORTH, 4);
                  level.setBlockAndUpdate(orePos, Blocks.IRON_ORE.defaultBlockState());
                  JiuweiToolEvents.onBreak(new BlockEvent.BreakEvent(level, orePos, level.getBlockState(orePos), p));
                  ItemEntity drop = new ItemEntity(level, (double)orePos.getX() + 0.5D, (double)orePos.getY() + 0.5D, (double)orePos.getZ() + 0.5D, new ItemStack(Items.RAW_IRON));
                  level.addFreshEntity(drop);
                  boolean smelted = drop.getItem().is(Items.IRON_INGOT);
                  int miningLevel = EnchantmentHelper.getItemEnchantmentLevel((Enchantment)JiuweiMod.QUICK_MINING.get(), tool);
                  LOG.info("[\u5546\u6d4b] \u5de5\u5177\u9644\u9b54\uff1a\u5feb\u901f\u6316\u6398\u7b49\u7ea7={}\uff08\u671f\u671b 1\uff09\u00b7 \u7194\u70bc\u6389\u843d \u7c97\u94c1 -> {} \u00b7 \u5224\u5b9a={}", new Object[]{miningLevel, drop.getItem().getItem(), miningLevel == 1 && smelted ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  drop.discard();
                  level.removeBlock(orePos, false);
                  p.setItemInHand(InteractionHand.MAIN_HAND, held);
                  break;
               }
               case 374: {
                  boolean linked = LinkState.isLinked(p);
                  float playerMax = p.getMaxHealth();
                  float foxMax = fox != null ? fox.getMaxHealth() : -1.0F;
                  int nvTicks = 640;
                  boolean ok = linked && Math.abs(playerMax - 100.0F) < 0.6F && Math.abs(foxMax - 300.0F) < 0.6F && nvTicks == 640;
                  LOG.info("[\u5546\u6d4b] \u751f\u547d\u63d0\u5347\uff1a\u94fe\u63a5={} \u00b7 \u73a9\u5bb6\u4e0a\u9650={}\uff08\u671f\u671b 100\uff09\u00b7 \u4e5d\u5c3e\u4e0a\u9650={}\uff08\u671f\u671b 300\uff09 \u00b7 \u591c\u89c6\u5237\u65b0={} tick\uff08\u671f\u671b 640 = 32 \u79d2\uff09\u00b7 \u5224\u5b9a={}", new Object[]{linked, fmt((double)playerMax), fmt((double)foxMax), nvTicks, ok ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 375: {
                  DamageSource magic = level.damageSources().magic();
                  boolean globalLinked = LinkState.isLinkedGlobally(p.server, p.getUUID());
                  boolean linkedHurtable = fox != null && !fox.isInvulnerableTo(magic);
                  boolean ownerSameDim = fox != null && fox.getOwner() instanceof ServerPlayer;
                  CompoundTag pd = p.getPersistentData();
                  boolean wasLinked = pd.getBoolean("jiuwei:linked");
                  pd.putBoolean("jiuwei:linked", false);
                  boolean unlinkedImmune = fox != null && fox.isInvulnerableTo(magic);
                  pd.putBoolean("jiuwei:linked", wasLinked);
                  LOG.info("[\u5546\u6d4b] \u8de8\u7ef4\u5ea6\u94fe\u63a5\u5224\u5b9a\uff1a\u5168\u5c40\u67e5\u8868\u5df2\u94fe\u63a5={}\uff08\u5e94 true\uff09\u00b7 \u540c\u7ef4\u5ea6getOwner\u53ef\u7528={} \u00b7 \u94fe\u63a5\u65f6\u53ef\u6328\u6253={}\uff08\u5e94 true\uff09\u00b7 \u65ad\u5f00\u540e\u65e0\u654c={}\uff08\u5e94 true\uff09\u00b7 \u5224\u5b9a={}", new Object[]{globalLinked, ownerSameDim, linkedHurtable, unlinkedImmune, globalLinked && linkedHurtable && unlinkedImmune ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 376: {
                  JiuweiShopTest.ImmuneZombie imm = new JiuweiShopTest.ImmuneZombie(level);
                  imm.moveTo(p.getX() + 3.0D, p.getY(), p.getZ());
                  imm.setNoAi(true);
                  level.addFreshEntity(imm);
                  float before = imm.getHealth();
                  boolean pierced = TrueDamage.hit(imm, 7.0F, level.damageSources().playerAttack(p));
                  float after = imm.getHealth();
                  LOG.info("[\u5546\u6d4b] \u673a\u5236\u602a\u7a7f\u900f\uff1a\u514d\u75ab\u602a\u8840\u91cf {} -> {}\uff08\u5e94 -7\uff09\u00b7 \u5f3a\u6253\u8fd4\u56de={} \u00b7 \u5224\u5b9a={}", new Object[]{fmt((double)before), fmt((double)after), pierced, before - after > 6.9F ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  imm.discard();
                  break;
               }
               case 378: {
                  JiuweiShopTest.ImmuneZombie a = new JiuweiShopTest.ImmuneZombie(level);
                  a.moveTo(p.getX() + 3.0D, p.getY(), p.getZ() + 3.0D);
                  a.setNoAi(true);
                  level.addFreshEntity(a);
                  JiuweiShopTest.ImmuneZombie b = new JiuweiShopTest.ImmuneZombie(level);
                  b.moveTo(p.getX() - 3.0D, p.getY(), p.getZ() - 3.0D);
                  b.setNoAi(true);
                  level.addFreshEntity(b);

                  for(int i = 0; i < 3; ++i) {
                     if (fox != null) {
                        fox.doHurtTarget(a);
                     }
                  }

                  boolean foxKilled = !a.isAlive();

                  for(int i = 0; i < 3; ++i) {
                     JiuweiCombatEvents.strike(b, p, level.damageSources().playerAttack(p), 200.0F);
                  }

                  boolean playerKilled = !b.isAlive();
                  LOG.info("[\u5546\u6d4b] \u4e09\u51fb\u62b9\u9664\uff08\u514d\u75ab\u602a\uff09\uff1a\u4e5d\u5c3e\u4e09\u4e0b\u540e\u5b58\u6d3b={} \u00b7 \u73a9\u5bb6\u4e09\u4e0b\u540e\u5b58\u6d3b={} \u00b7 \u5224\u5b9a={}", new Object[]{a.isAlive(), b.isAlive(), foxKilled && playerKilled ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  a.discard();
                  b.discard();
                  break;
               }
               case 380: {
                  Wallet.set(p, 0);
                  int lv0 = BagStore.level(p);
                  int size0 = BagStore.size(p);
                  boolean blocked = !BagStore.upgrade(p);
                  int lvBlocked = BagStore.level(p);
                  give(p, Items.OAK_PLANKS, 10);
                  give(p, Items.IRON_INGOT, 1);
                  boolean up = BagStore.upgrade(p);
                  int lv1 = BagStore.level(p);
                  int size1 = BagStore.size(p);
                  boolean matsGone = countOf(p, Items.OAK_PLANKS) == 0 && countOf(p, Items.IRON_INGOT) == 0;
                  LOG.info("[\u5546\u6d4b] \u884c\u56ca\u5347\u7ea7\uff1a\u7a7a\u624b\u88ab\u62e6={} \u00b7 \u7b49\u7ea7 {}\u2192{}\u2192{} \u00b7 \u5bb9\u91cf {}\u2192{}\uff08\u6bcf\u7ea7 +10\uff09 \u00b7 \u6750\u6599\u5df2\u6263={} \u00b7 \u5224\u5b9a={}", new Object[]{blocked, lv0, lvBlocked, lv1, size0, size1, matsGone, blocked && lvBlocked == lv0 && up && lv1 == lv0 + 1 && size1 == size0 + 10 ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 382: {
                  for(int lv = BagStore.level(p); lv < 8; lv = BagStore.level(p)) {
                     giveAllForLevel(p, lv);
                     if (!BagStore.upgrade(p)) {
                        break;
                     }
                  }

                  int slots = BagStore.secureSlots(p);
                  int free = -1;

                  for(int i = 9; i <= 35; ++i) {
                     if (p.getInventory().getItem(i).isEmpty()) {
                        free = i;
                        break;
                     }
                  }

                  boolean stored = false;
                  boolean withdrew = false;
                  if (free >= 0) {
                     p.getInventory().setItem(free, new ItemStack(Items.DIAMOND, 3));
                     BagStore.secureStore(p, -1, free - 9);
                     stored = p.getInventory().getItem(free).isEmpty() && ((ItemStack)BagStore.secure(p).get(0)).is(Items.DIAMOND);
                     BagStore.secureWithdraw(p, 0);
                     withdrew = ((ItemStack)BagStore.secure(p).get(0)).isEmpty() && countOf(p, Items.DIAMOND) >= 3;
                  }

                  LOG.info("[\u5546\u6d4b] \u884c\u56ca\u9ec4\u683c\uff1a\u7b49\u7ea7={} \u00b7 \u89e3\u9501\u9ec4\u683c={} \u4e2a\uff08\u671f\u671b 1\uff09\u00b7 \u5bb9\u91cf={} \u683c \u00b7 \u5b58\u5165={} \u00b7 \u53d6\u56de={} \u00b7 \u5224\u5b9a={}", new Object[]{BagStore.level(p), slots, BagStore.size(p), stored, withdrew, slots == 1 && stored && withdrew ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 383: {
                  WanderingTrader t = SupplyTrader.spawnNear(level, p);
                  if (t == null) {
                     LOG.info("[\u5546\u6d4b] \u4e5d\u5c3e\u8865\u7ed9\u5175\uff1a\u5b9e\u4f53\u521b\u5efa\u5931\u8d25 \u00b7 \u5224\u5b9a=\u4e0d\u901a\u8fc7");
                  } else {
                     boolean isSupply = SupplyTrader.isSupply(t);
                     boolean glowing = t.isCurrentlyGlowing();
                     boolean invul = t.isInvulnerable();
                     boolean persist = t.isPersistenceRequired();
                     String name = t.getCustomName() == null ? "\u65e0" : t.getCustomName().getString();
                     p.getPersistentData().remove("jiuwei:refill_cd");
                     int plateBefore = countOf(p, (Item)JiuweiMod.ARMOR_PLATE.get());
                     boolean supplied = Supply.refillNow(p, t.blockPosition());
                     int plateAfter = countOf(p, (Item)JiuweiMod.ARMOR_PLATE.get());
                     LOG.info("[\u5546\u6d4b] \u4e5d\u5c3e\u8865\u7ed9\u5175\uff1a\u8bc6\u522b={} \u00b7 \u53d1\u5149={} \u00b7 \u65e0\u654c={} \u00b7 \u4e0d\u6d88\u5931={} \u00b7 \u540d\u5b57={} \u00b7 \u8865\u7ed9={} \u00b7 \u62a4\u7532\u677f {}\u2192{} \u00b7 \u5224\u5b9a={}", new Object[]{isSupply, glowing, invul, persist, name, supplied, plateBefore, plateAfter, isSupply && glowing && invul && persist && supplied && plateAfter >= plateBefore + 6 ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                     t.discard();
                     p.getPersistentData().remove("jiuwei:refill_cd");
                  }
                  break;
               }
               case 384: {
                  p.getInventory().setItem(9, new ItemStack(Items.NETHERITE_INGOT, 1));
                  if (!((ItemStack)BagStore.secure(p).get(0)).isEmpty()) {
                     BagStore.secureWithdraw(p, 0);
                  }

                  BagStore.secureStore(p, 0, 0);
                  boolean putIn = ((ItemStack)BagStore.secure(p).get(0)).is(Items.NETHERITE_INGOT);
                  BagStore.onDeath(p);
                  BagStore.onRespawn(p);
                  boolean kept = ((ItemStack)BagStore.secure(p).get(0)).is(Items.NETHERITE_INGOT);
                  BagStore.secureWithdraw(p, 0);
                  LOG.info("[\u5546\u6d4b] \u9ec4\u683c\u6b7b\u4ea1\u4fdd\u62a4\uff1a\u653e\u5165={} \u00b7 \u6b7b\u4ea1+\u590d\u6d3b\u540e\u4ecd\u5728={} \u00b7 \u5224\u5b9a={}", new Object[]{putIn, kept, putIn && kept ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 385: {
                  BlockPos anvilPos = p.blockPosition().relative(Direction.NORTH, 3);
                  level.setBlockAndUpdate(anvilPos, Blocks.ANVIL.defaultBlockState());
                  BlockHitResult anvilHit = new BlockHitResult(Vec3.atCenterOf(anvilPos), Direction.UP, anvilPos, false);
                  PlayerInteractEvent.RightClickBlock anvilEvent = new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, anvilPos, anvilHit);
                  JiuweiAnvilEvents.onRightClickBlock(anvilEvent);
                  boolean vanillaFree = !anvilEvent.isCanceled();
                  BlockPos jwPos = p.blockPosition().relative(Direction.NORTH, 5);
                  level.setBlockAndUpdate(jwPos, ((Block)JiuweiMod.JIUWEI_ANVIL.get()).defaultBlockState());
                  BlockState jwState = level.getBlockState(jwPos);
                  float progress = ((Block)JiuweiMod.JIUWEI_ANVIL.get()).getDestroyProgress(jwState, p, level, jwPos);
                  boolean unbreakable = progress <= 0.0F;
                  boolean hasBe = level.getBlockEntity(jwPos) instanceof JiuweiAnvilBlockEntity;
                  BlockHitResult jwHit = new BlockHitResult(Vec3.atCenterOf(jwPos), Direction.UP, jwPos, false);
                  // 0.4.134：普通右键 = 原版修复和命名；潜行右键 = 锻造面板
                  p.setShiftKeyDown(true);
                  InteractionResult useRes = ((Block)JiuweiMod.JIUWEI_ANVIL.get()).use(jwState, level, jwPos, p, InteractionHand.MAIN_HAND, jwHit);
                  p.setShiftKeyDown(false);
                  boolean opensForge = useRes == InteractionResult.CONSUME;
                  boolean anvilMenuOk = false;

                  try {
                     ContainerLevelAccess access = ContainerLevelAccess.create(level, anvilPos);
                     p.openMenu(new SimpleMenuProvider((id, inv, pp) -> new AnvilMenu(id, inv, access), Component.translatable("container.repair")));
                     anvilMenuOk = p.containerMenu instanceof AnvilMenu;
                     p.closeContainer();
                  } catch (Throwable var34) {
                     LOG.info("[\u5546\u6d4b] \u539f\u7248\u94c1\u7827\u754c\u9762\u5f02\u5e38\uff1a{}", var34.toString());
                  }

                  LOG.info("[\u5546\u6d4b] \u94c1\u7827\u5206\u6d41\uff1a\u539f\u7248\u94c1\u7827\u4e0d\u88ab\u62e6={}\uff08\u5e94 true\uff09\u00b7 \u4e5d\u5c3e\u94c1\u7827\u6316\u4e0d\u52a8={} \u00b7 \u65b9\u5757\u5b9e\u4f53\u5728={} \u00b7 \u53f3\u952e\u5f00\u953b\u9020\u53f0={} \u00b7 \u539f\u7248\u4fee\u590d\u547d\u540d\u53ef\u5f00={} \u00b7 \u5224\u5b9a={}", new Object[]{vanillaFree, unbreakable, hasBe, opensForge, anvilMenuOk, vanillaFree && unbreakable && hasBe && opensForge && anvilMenuOk ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  level.removeBlock(anvilPos, false);
                  level.removeBlock(jwPos, false);
                  break;
               }
               case 386: {
                  if (fox != null) {
                     fox.discard();
                  }

                  LOG.info("[\u5546\u6d4b] \u5df2\u6e05\u7406\u4e5d\u5c3e");
                  break;
               }
               case 387: {
                  ItemStack sword = new ItemStack(Items.IRON_SWORD);
                  p.getInventory().selected = 0;
                  p.getInventory().setItem(0, sword);
                  boolean wasInsta = p.getAbilities().instabuild;
                  p.getAbilities().instabuild = false;
                  int lv0 = WeaponUpgrade.getLevel(p.getMainHandItem());
                  int xp0 = p.experienceLevel;
                  give(p, (Item)JiuweiMod.IRON_PLATE.get(), 40);
                  give(p, Items.IRON_INGOT, 10);
                  boolean ok1 = WeaponUpgrade.tryForge(p);
                  int lv1 = WeaponUpgrade.getLevel(p.getMainHandItem());
                  int plateLeft = countOf(p, (Item)JiuweiMod.IRON_PLATE.get());

                  for(int i = 0; i < p.getInventory().getContainerSize(); ++i) {
                     ItemStack s = p.getInventory().getItem(i);
                     if (s.is((Item)JiuweiMod.IRON_PLATE.get()) || s.is(Items.IRON_INGOT)) {
                        s.setCount(0);
                     }
                  }

                  boolean ok2 = WeaponUpgrade.tryForge(p);
                  int lv2 = WeaponUpgrade.getLevel(p.getMainHandItem());
                  p.getAbilities().instabuild = wasInsta;
                  boolean pass387 = ok1 && lv1 == lv0 + 1 && plateLeft == 40 - WeaponUpgrade.forgePlates(lv0) && p.experienceLevel == xp0 && !ok2 && lv2 == lv1;
                  LOG.info("[\u5546\u6d4b] \u953b\u9020\u53f0\u953b\u9020\uff1a{} \u7ea7->{} \u7ea7 \u00b7 \u94c1\u7247\u5269 {}/40 \u00b7 \u7ecf\u9a8c\u4e0d\u53d8={} \u00b7 \u7a7a\u624b\u6750\u6599\u88ab\u62e6={} \u00b7 \u5224\u5b9a={}", new Object[]{lv0, lv1, plateLeft, p.experienceLevel == xp0, !ok2 && lv2 == lv1, pass387 ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 388: {
                  StringBuilder counts = new StringBuilder();
                  boolean okShots = true;

                  for(int lv = 0; lv <= 3; ++lv) {
                     int shots = SalvoEnchantment.shots(lv);
                     counts.append(lv).append("\u7ea7=").append(shots).append("\u53d1 ");
                     if (shots != lv + 1) {
                        okShots = false;
                     }
                  }

                  boolean notGun = !SalvoEnchantment.isLauncher(new ItemStack(Items.DIAMOND_SWORD));
                  boolean hooked = RpgSalvo.ready();
                  LOG.info("[\u5546\u6d4b] \u9f50\u5c04\uff1a{} \u00b7 \u5251\u4e0d\u7ed9\u9644={} \u00b7 tacz \u4e8b\u4ef6\u5df2\u63a5={} \u00b7 \u5224\u5b9a={}", new Object[]{counts.toString().trim(), notGun, hooked, okShots && notGun ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 389: {
                  boolean hardcore = level.getLevelData().isHardcore();
                  boolean can = HardcoreRevive.canRevive(p);
                  int left = HardcoreRevive.left(p);
                  boolean ok = !hardcore ? !can : true;
                  LOG.info("[\u5546\u6d4b] \u5feb\u901f\u590d\u82cf\uff1a\u96be\u5ea6\u6781\u9650={} \u00b7 \u53ef\u9876\u6b7b\u4ea1={} \u00b7 \u5269\u4f59\u6b21\u6570={}\uff08\u4e0a\u9650 {}\uff09 \u00b7 \u590d\u6d3b\u9ad8\u5ea6={} \u683c \u00b7 \u5224\u5b9a={}", new Object[]{hardcore, can, left, 2, 200, ok && left == 2 ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 390: {
                  LOG.info("[\u5546\u6d4b] \u81ea\u68c0\u7ed3\u675f");
                  break;
               }
               case 391: {
                  BlockPos bp = p.blockPosition();
                  String[] cur = BiomeFlavor.linesFor(level, bp);
                  String biome = (String)level.getBiome(bp).unwrapKey().map((k) -> k.location().toString()).orElse("?");
                  boolean hasLines = cur != null && cur.length > 0;
                  boolean poolsDiffer = BiomeFlavor.DESERT != BiomeFlavor.SNOW && BiomeFlavor.CAVE != BiomeFlavor.NETHER;
                  boolean desertHasLines = BiomeFlavor.DESERT.length >= 3 && BiomeFlavor.SNOW.length >= 3;
                  LOG.info("[\u5546\u6d4b] \u7fa4\u7cfb\u53f0\u8bcd\uff1a\u5f53\u524d\u7fa4\u7cfb={} \u00b7 \u53d6\u5230\u53f0\u8bcd\u6c60 {} \u6761 \u00b7 \u6c60\u5b50\u4e92\u76f8\u72ec\u7acb={} \u00b7 \u6c99\u6f20/\u96ea\u539f\u5404\u22653 \u53e5={} \u00b7 \u5224\u5b9a={}", new Object[]{biome, cur == null ? 0 : cur.length, poolsDiffer, desertHasLines, hasLines && poolsDiffer && desertHasLines ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 392: {
                  Cow cow = new Cow(EntityType.COW, level);
                  cow.moveTo(p.getX() + 4.0D, p.getY(), p.getZ());
                  cow.setNoAi(true);
                  level.addFreshEntity(cow);
                  Animal picked = AnimalChatter.forceTick(p);
                  boolean moved = picked != null && picked.getDeltaMovement().horizontalDistanceSqr() > 1.0E-6D;
                  String[] cowPool = AnimalChatter.poolForType("cow");
                  String[] pigPool = AnimalChatter.poolForType("pig");
                  boolean poolsOk = cowPool.length >= 3 && pigPool.length >= 2 && cowPool != pigPool;
                  LOG.info("[\u5546\u6d4b] \u52a8\u7269\u53f0\u8bcd\uff1a\u9644\u8fd1\u52a8\u7269\u88ab\u62bd\u4e2d={} \u00b7 \u5b83\u505a\u4e86\u52a8\u4f5c={} \u00b7 \u725b\u53f0\u8bcd {} \u53e5 / \u732a {} \u53e5 \u00b7 \u5224\u5b9a={}", new Object[]{picked == null ? "\u65e0" : picked.getType().toString(), moved, cowPool.length, pigPool.length, picked != null && poolsOk ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  cow.discard();
                  break;
               }
               case 393: {
                  WanderingTrader trader = (WanderingTrader)EntityType.WANDERING_TRADER.create(level);
                  if (trader == null) {
                     LOG.info("[\u5546\u6d4b] \u4e5d\u5c3e\u884c\u5546\uff1a\u5b9e\u4f53\u521b\u5efa\u5931\u8d25 \u00b7 \u5224\u5b9a=\u4e0d\u901a\u8fc7");
                  } else {
                     trader.moveTo(p.getX() + 6.0D, p.getY(), p.getZ());
                     SpecialTrader.mark(trader);
                     level.addFreshEntity(trader);
                     boolean special = SpecialTrader.isSpecial(trader);
                     boolean glowing = trader.isCurrentlyGlowing();
                     boolean invul = trader.isInvulnerable();
                     boolean persist = trader.isPersistenceRequired();
                     String name = trader.getCustomName() == null ? "\u65e0" : trader.getCustomName().getString();
                     LOG.info("[\u5546\u6d4b] \u4e5d\u5c3e\u884c\u5546\uff1a\u8bc6\u522b={} \u00b7 \u53d1\u5149={} \u00b7 \u65e0\u654c={} \u00b7 \u4e0d\u6d88\u5931={} \u00b7 \u540d\u5b57={} \u00b7 \u5224\u5b9a={}", new Object[]{special, glowing, invul, persist, name, special && glowing && invul && persist ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                     trader.discard();
                  }
                  break;
               }
               case 394: {
                  boolean preBanned = p.getPersistentData().getBoolean("jiuwei:egg_refused");
                  p.getPersistentData().remove("jiuwei:egg_refused");
                  String boundRaw = p.getPersistentData().getString("jiuwei:bound_fox");
                  FoxBinding.clear(p);
                  removeAllOf(p, (Item)JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get());
                  int droppedEggs = discardLooseEggs(p);
                  boolean lostState = EggRestock.canRestock(p);
                  Wallet.set(p, 1000);
                  int before = countOf(p, (Item)JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get());
                  Shop.purchase(p, (byte)4);
                  int after = countOf(p, (Item)JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get());
                  int coins = Wallet.get(p);
                  int before2 = Wallet.get(p);
                  Shop.purchase(p, (byte)4);
                  int after2 = countOf(p, (Item)JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get());
                  boolean deniedWithEgg = after2 == after && Wallet.get(p) == before2;
                  if (!boundRaw.isEmpty()) {
                     p.getPersistentData().putString("jiuwei:bound_fox", boundRaw);
                  }

                  LOG.info("[\u5546\u6d4b] \u4e5d\u5c3e\u86cb\u8865\u529e\uff1a\u4e22\u86cb\u72b6\u6001={}\uff08\u6e05\u5730\u4e0a {} \u679a\uff09\u00b7 \u86cb {} -> {} \u679a \u00b7 \u91d1\u5e01\u5269 {}\uff08\u671f\u671b 0\uff09 \u00b7 \u6709\u86cb\u518d\u4e70\u88ab\u62d2={} \u00b7 \u65e7\u62d2\u5356\u6807\u8bb0={} \u00b7 \u5224\u5b9a={}", new Object[]{lostState, droppedEggs, before, after, coins, deniedWithEgg, preBanned, lostState && after == before + 1 && coins == 0 && deniedWithEgg ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 395: {
                  p.getInventory().add(new ItemStack((ItemLike)JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get()));
                  EggEvent.debugTrigger(p);
                  boolean talking = EggEvent.inTalk(p);
                  EggEvent.onReply(p, "\u4e0d\u80fd");
                  EggEvent.onReply(p, "\u4e0d\u786e\u8ba4");
                  boolean ended = !EggEvent.inTalk(p);
                  boolean banned = p.getPersistentData().getBoolean("jiuwei:egg_refused");
                  boolean awarded = advancementDone(p, "lone_walk");
                  LOG.info("[\u5546\u6d4b] \u86cb\u5bf9\u8bdd\uff1a\u5f00\u573a={} \u00b7 \u7ed3\u675f\u540e={} \u00b7 \u884c\u5546\u62d2\u5356={} \u00b7 \u6210\u5c31\u72ec\u81ea\u884c\u52a8={} \u00b7 \u5224\u5b9a={}", new Object[]{talking, ended, banned, awarded, talking && ended && banned && awarded ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  p.getPersistentData().remove("jiuwei:egg_refused");
                  break;
               }
               case 397: {
                  AttributeInstance hpAttr = p.getAttribute(Attributes.MAX_HEALTH);
                  double baseBackup = hpAttr.getBaseValue();
                  boolean hadMark = ArmorPlates.hasMaxHealth(p);
                  float hpBackup = p.getHealth();
                  p.getPersistentData().remove("jiuwei:book_max_health");
                  ArmorPlates.applyMaxHealthModifier(p);
                  float plainMax = p.getMaxHealth();
                  LowHpGuard.reset(p);
                  p.setHealth(4.0F);
                  LowHpGuard.tick(p);
                  float afterPlain = p.getHealth();
                  ArmorPlates.applyBook(p, Kind.MAXHEALTH);
                  LowHpGuard.reset(p);
                  float markedMax = p.getMaxHealth();
                  p.setHealth(4.0F);
                  LowHpGuard.tick(p);
                  float afterMarked = p.getHealth();
                  hpAttr.setBaseValue(8.0D);
                  LowHpGuard.checkCaps(p);
                  float squashedMax = p.getMaxHealth();
                  hpAttr.setBaseValue(baseBackup);
                  LowHpGuard.checkCaps(p);
                  float restoredMax = p.getMaxHealth();
                  boolean ok397 = Math.abs(afterPlain - 14.0F) < 0.6F && Math.abs(afterMarked - 19.0F) < 0.6F && Math.abs(markedMax - plainMax * 1.5F) < 0.6F && squashedMax >= 29.9F && Math.abs(restoredMax - markedMax) < 0.6F;
                  LOG.info("[\u5546\u6d4b] \u751f\u547d\u4fdd\u9669\uff1a\u65e0\u94ed\u523b\u4e0a\u9650={} \u4f4e\u8840\u8865\u540e={} \u00b7 \u6709\u94ed\u523b\u4e0a\u9650={} \u4f4e\u8840\u8865\u540e={} \u00b7 \u4e0a\u9650\u88ab\u538b\u540e={} \u6062\u590d\u540e={} \u00b7 \u5224\u5b9a={}", new Object[]{fmt((double)plainMax), fmt((double)afterPlain), fmt((double)markedMax), fmt((double)afterMarked), fmt((double)squashedMax), fmt((double)restoredMax), ok397 ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  if (!hadMark) {
                     p.getPersistentData().remove("jiuwei:book_max_health");
                  }

                  ArmorPlates.applyMaxHealthModifier(p);
                  LowHpGuard.reset(p);
                  p.setHealth(Math.min(hpBackup, (float)hpAttr.getValue()));
                  break;
               }
               case 399: {
                  int platesBefore = countOf(p, (Item)JiuweiMod.ARMOR_PLATE.get());
                  p.getPersistentData().remove("jiuwei_starter_kit");
                  boolean given = StarterKit.grantIfFirst(p);
                  int platesAfter = countOf(p, (Item)JiuweiMod.ARMOR_PLATE.get());
                  String ammoId = null;

                  for(int i = 0; i < p.getInventory().getContainerSize(); ++i) {
                     ItemStack st = p.getInventory().getItem(i);
                     if (!st.isEmpty()) {
                        String a = TaczLink.ammoIdOf(st);
                        if (a != null) {
                           ammoId = a;
                           break;
                        }
                     }
                  }

                  int ammo = ammoId == null ? 0 : TaczLink.inventoryAmmoCount(p, ammoId);
                  LOG.info("[\u5546\u6d4b] \u5f00\u5c40\u8865\u7ed9\uff1a\u53d1\u653e={} \u00b7 \u62a4\u7532\u677f {}\u2192{} \u00b7 \u67aa\u5f39\u836f\u7c7b\u578b={} \u00b7 \u80cc\u5305\u5f39\u836f={} \u00b7 \u5224\u5b9a={}", new Object[]{given, platesBefore, platesAfter, ammoId, ammo, given && platesAfter >= platesBefore + 6 && ammoId != null && ammo > 0 ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 400: {
                  boolean linked = EggRestock.alreadyLinked(p);
                  removeAllOf(p, (Item)JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get());
                  ItemStack eggStack = new ItemStack((ItemLike)JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get());
                  boolean noEgg = EggRestock.canRestock(p);
                  give(p, (Item)JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get(), 1);
                  boolean bagEgg = EggRestock.canRestock(p);
                  removeAllOf(p, (Item)JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get());
                  ServerLevel level0 = p.serverLevel();
                  ItemEntity item = new ItemEntity(level0, p.getX() + 1.0D, p.getY() + 1.0D, p.getZ(), eggStack);
                  item.setPickUpDelay(40);
                  level0.addFreshEntity(item);
                  boolean groundEgg = EggRestock.canRestock(p);
                  item.discard();
                  boolean cleared = EggRestock.canRestock(p);
                  boolean pass = linked ? !noEgg && !bagEgg && !groundEgg : noEgg && !bagEgg && !groundEgg && cleared;
                  LOG.info("[\u5546\u6d4b] \u627e\u56de\u86cb\u5165\u53e3\uff1a\u5df2\u7ed1\u4e5d\u5c3e={} \u00b7 \u65e0\u86cb\u53ef\u4e70={} \u00b7 \u80cc\u5305\u6709\u86cb\u9690\u85cf={} \u00b7 \u5730\u4e0a\u6709\u86cb\u9690\u85cf={} \u00b7 \u6e05\u7a7a\u6062\u590d={} \u00b7 \u5224\u5b9a={}", new Object[]{linked, noEgg, !bagEgg, !groundEgg, cleared, pass ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 401: {
                  String def = TalkRate.getMode();
                  TalkRate.setMode("quiet");
                  int quiet = TalkRate.nextCooldown(p.getRandom());
                  TalkRate.setMode("chatty");
                  int chatty = TalkRate.nextCooldown(p.getRandom());
                  boolean off = TalkRate.speakIdle();
                  TalkRate.setMode("off");
                  boolean offSpeak = TalkRate.speakIdle();
                  TalkRate.setMode(def);
                  boolean pass = chatty < quiet && quiet >= 1200 && chatty <= 600 && off && !offSpeak;
                  LOG.info("[\u5546\u6d4b] \u8bdd\u75e8\u6863\u4f4d\uff1a\u9ed8\u8ba4={} \u00b7 \u8bdd\u75e8\u51b7\u5374={}tick \u00b7 \u5b89\u9759\u51b7\u5374={}tick \u00b7 \u5b89\u9759\u4e0d\u95f2\u8c08={} \u00b7 \u5224\u5b9a={}", new Object[]{def, chatty, quiet, !offSpeak, pass ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 402: {
                  ItemStack sniper = TaczShop.buildGun(new ResourceLocation("tacz", "m700"));
                  ItemStack rifle = TaczShop.buildGun(new ResourceLocation("tacz", "ak47"));
                  boolean sniperOk = sniper != null && !sniper.isEmpty() && ExplosiveAmmoEnchantment.isSniper(sniper);
                  boolean rifleNo = rifle != null && !rifle.isEmpty() && !ExplosiveAmmoEnchantment.isSniper(rifle);
                  boolean canEnchant = sniperOk && JiuweiMod.EXPLOSIVE_AMMO.get() != null && ((Enchantment)JiuweiMod.EXPLOSIVE_AMMO.get()).canEnchant(sniper);
                  boolean eventOk = ExplosiveAmmo.eventReady();
                  LOG.info("[\u5546\u6d4b] \u7206\u70b8\u5f39\u836f\uff1aM700\u8ba4\u72d9\u51fb={} \u00b7 AK47\u62d2\u7edd={} \u00b7 \u53ef\u9644\u9b54={} \u00b7 tacz\u547d\u4e2d\u4e8b\u4ef6={} \u00b7 \u5224\u5b9a={}", new Object[]{sniperOk, rifleNo, canEnchant, eventOk, sniperOk && rifleNo && canEnchant && eventOk ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 403: {
                  p.getPersistentData().remove("jiuwei:spawn_choice");
                  BlockPos pos = p.blockPosition();
                  SpawnChoice.apply(p, 0, true);
                  boolean tagged = p.getPersistentData().getBoolean("jiuwei:spawn_choice");
                  BlockPos shared = p.serverLevel().getSharedSpawnPos();
                  boolean near = Math.abs(shared.getX() - pos.getX()) <= 7 && Math.abs(shared.getZ() - pos.getZ()) <= 7;
                  LOG.info("[\u5546\u6d4b] \u51fa\u751f\u65b9\u5f0f\uff1a\u5df2\u8bb0\u5f55\u9009\u62e9={} \u00b7 \u4e16\u754c\u51fa\u751f\u70b9={} \u00b7 \u73a9\u5bb6\u811a\u4e0b={} \u00b7 \u5224\u5b9a={}", new Object[]{tagged, shared, pos, tagged && near ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 405: {
                  KillStreak.forget(p.getUUID());
                  Zombie zombie = (Zombie)EntityType.ZOMBIE.create(level);
                  long base = level.getGameTime();
                  boolean k1 = KillStreak.record(p, zombie, base);
                  boolean k2 = KillStreak.record(p, zombie, base + 5L);
                  boolean k3 = KillStreak.record(p, zombie, base + 10L);
                  boolean k4 = KillStreak.record(p, zombie, base + 15L);
                  boolean k5 = KillStreak.record(p, zombie, base + 5000L);
                  if (zombie != null) {
                     zombie.discard();
                  }

                  boolean pass405 = !k1 && !k2 && k3 && !k4 && !k5;
                  LOG.info("[\u5546\u6d4b] \u8fde\u6740\u53f0\u8bcd\uff1a1\u6b21={} \u00b7 2\u6b21={} \u00b7 3\u6b21={}\uff08\u5e94 true\uff09\u00b7 \u7b2c4\u6b21\u91cd\u7f6e={} \u00b7 \u8d85\u7a97\u53e3={} \u00b7 \u5224\u5b9a={}", new Object[]{k1, k2, k3, k4, k5, pass405 ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 406: {
                  p.getPersistentData().remove("jiuwei:book_quick_mining");
                  boolean wasInsta2 = p.getAbilities().instabuild;
                  p.getAbilities().instabuild = false;
                  ItemStack book = new ItemStack((ItemLike)JiuweiMod.QUICK_MINING_BOOK.get());
                  p.getInventory().selected = 0;
                  p.getInventory().setItem(0, book);
                  boolean beforeMark = ArmorPlates.hasQuickMining(p);
                  InteractionResultHolder<ItemStack> res = book.getItem().use(level, p, InteractionHand.MAIN_HAND);
                  boolean afterMark = ArmorPlates.hasQuickMining(p);
                  p.getAbilities().instabuild = wasInsta2;
                  boolean consumed = p.getInventory().getItem(0).isEmpty();
                  boolean pass406 = !beforeMark && afterMark && consumed && res.getResult() == InteractionResult.SUCCESS;
                  LOG.info("[\u5546\u6d4b] \u5feb\u901f\u6316\u6398\u4e66\u53f3\u952e\u94ed\u523b\uff1a\u94ed\u523b\u524d={} \u00b7 \u94ed\u523b\u540e={} \u00b7 \u4e66\u5df2\u6d88\u8017={} \u00b7 \u5224\u5b9a={}", new Object[]{beforeMark, afterMark, consumed, pass406 ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 407: {
                  ItemStack pick = new ItemStack(Items.DIAMOND_PICKAXE);
                  boolean available = false;

                  for(int i = 0; i < 60 && !available; ++i) {
                     for(EnchantmentInstance inst : EnchantmentHelper.getAvailableEnchantmentResults(30, pick, true)) {
                        if (inst.enchantment == JiuweiMod.SMELT.get()) {
                           available = true;
                           break;
                        }
                     }
                  }

                  boolean canEnchant = ((Enchantment)JiuweiMod.SMELT.get()).canEnchant(pick);
                  ItemStack smeltBook = JiuweiMod.enchantBook((Enchantment)JiuweiMod.SMELT.get(), 1);
                  ListTag stored = EnchantedBookItem.getEnchantments(smeltBook);
                  boolean bookOk = smeltBook.is(Items.ENCHANTED_BOOK) && stored.size() == 1 && ForgeRegistries.ENCHANTMENTS.getKey((Enchantment)JiuweiMod.SMELT.get()).toString().equals(stored.getCompound(0).getString("id")) && stored.getCompound(0).getShort("lvl") == 1 && ((Enchantment)JiuweiMod.SMELT.get()).canEnchant(new ItemStack(Items.IRON_PICKAXE));
                  boolean pass407 = available && canEnchant && bookOk;
                  LOG.info("[\u5546\u6d4b] \u7194\u70bc\u539f\u7248\u9644\u9b54\uff1a\u9644\u9b54\u53f0\u968f\u673a\u6c60\u80fd\u51fa={} \u00b7 \u9550\u53ef\u9644={} \u00b7 \u539f\u7248\u9644\u9b54\u4e66\u53ef\u9020={} \u00b7 \u5224\u5b9a={}", new Object[]{available, canEnchant, bookOk, pass407 ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 408: {
                  BlockPos spot = JiuweiAnvilSpawner.placeNear(level, p);
                  boolean placed = spot != null && level.getBlockState(spot).is((Block)JiuweiMod.JIUWEI_ANVIL.get());
                  boolean remembered = spot != null && Placed.get(level).anyWithin(spot, 1.0D);
                  if (spot != null) {
                     level.setBlockAndUpdate(spot, Blocks.AIR.defaultBlockState());
                  }

                  boolean pass408 = placed && remembered;
                  LOG.info("[\u5546\u6d4b] \u6751\u5e84\u5237\u65b0\u94c1\u7827\uff1a\u65b9\u5757\u5df2\u653e={} \u00b7 \u5b58\u6863\u8bb0\u4f4f={} \u00b7 \u4f4d\u7f6e={} \u00b7 \u5224\u5b9a={}", new Object[]{placed, remembered, spot, pass408 ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 409: {
                  List<ItemStack> fills = List.of(new ItemStack(Items.GOLDEN_APPLE), new ItemStack(Items.GOLDEN_CARROT), new ItemStack(Items.POTION));
                  boolean allOk = true;
                  String[] marks = new String[3];
                  int idx = 0;
                  Optional<CraftingRecipe> recipe = level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING).stream().filter((r) -> r.getId().equals(new ResourceLocation("jiuwei", "self_rescue_kit"))).findFirst();
                  if (recipe.isEmpty()) {
                     allOk = false;
                     marks[0] = marks[1] = marks[2] = "\u65e0\u914d\u65b9";
                  } else {
                     for(ItemStack fill : fills) {
                        List<Ingredient> left = new ArrayList(((CraftingRecipe)recipe.get()).getIngredients());
                        boolean hit = left.size() == 7 && takeMatches(left, new ItemStack(Items.STRING), 4) && takeMatches(left, new ItemStack(Items.WHITE_WOOL), 2) && takeMatches(left, fill, 1) && left.isEmpty() && ((CraftingRecipe)recipe.get()).getResultItem(level.registryAccess()).is((Item)JiuweiMod.SELF_RESCUE_KIT.get());
                        if (!hit) {
                           allOk = false;
                        }

                        marks[idx++] = hit ? "\u80fd\u5408" : "\u5408\u4e0d\u4e86";
                     }
                  }

                  LOG.info("[\u5546\u6d4b] \u81ea\u6551\u5305\u914d\u65b9\uff1a\u91d1\u82f9\u679c={} \u00b7 \u91d1\u80e1\u841d\u535c={} \u00b7 \u836f\u6c34={} \u00b7 \u5224\u5b9a={}", new Object[]{marks[0], marks[1], marks[2], allOk ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 410: {
                  ItemStack sniper = TaczShop.buildGun(new ResourceLocation("tacz", "m700"));
                  ItemStack book = JiuweiMod.enchantBook((Enchantment)JiuweiMod.EXPLOSIVE_AMMO.get(), 1);
                  ItemStack stuck = JiuweiAnvilBookEvents.applyBookToGun(sniper, book);
                  boolean gunEnchanted = !stuck.isEmpty() && EnchantmentHelper.getItemEnchantmentLevel((Enchantment)JiuweiMod.EXPLOSIVE_AMMO.get(), stuck) == 1;
                  ItemStack pickOut = JiuweiAnvilBookEvents.applyBookToGun(new ItemStack(Items.DIAMOND_PICKAXE), book);
                  boolean pickUntouched = pickOut.isEmpty();
                  int slot = p.getInventory().selected;
                  ItemStack before = p.getInventory().getItem(slot).copy();
                  p.getInventory().setItem(slot, stuck.isEmpty() ? sniper : stuck);
                  boolean hasExplosive = ExplosiveAmmo.hasExplosive(p);
                  p.getInventory().setItem(slot, before);
                  LOG.info("[\u5546\u6d4b] \u94c1\u7827\u8d34\u4e66\u5230\u67aa\uff1a\u67aa\u4e0a\u6709\u9644\u9b54={} \u00b7 \u9550\u4e0d\u7531\u672c\u6a21\u7ec4\u63a5\u7ba1={} \u00b7 \u4e3b\u624b\u67aa\u5224\u5b9a={} \u00b7 \u5224\u5b9a={}", new Object[]{gunEnchanted, pickUntouched, hasExplosive, gunEnchanted && pickUntouched && hasExplosive ? "\u901a\u8fc7" : "\u4e0d\u901a\u8fc7"});
                  break;
               }
               case 411: {
                  String boundBackup = p.getPersistentData().getString("jiuwei:bound_fox");
                  ServerLevel sLevel = (ServerLevel)p.level();
                  JiuweiFoxEntity testFox = (JiuweiFoxEntity)((EntityType)JiuweiMod.JIUWEI_FOX.get()).create(sLevel);
                  boolean fixtureOk = testFox != null;
                  if (fixtureOk) {
                     testFox.moveTo(p.getX() + 2.0D, p.getY(), p.getZ(), 0.0F, 0.0F);
                     sLevel.addFreshEntity(testFox);
                     testFox.tame(p);
                     p.getPersistentData().putString("jiuwei:bound_fox", testFox.getUUID().toString());
                  }

                  Vec3 from = p.position();
                  double distDetect = -1.0D;
                  double distPull = -1.0D;
                  boolean detected = false;
                  boolean pulled = false;
                  double playerMoved = 0.0D;

                  try {
                     FoxFollow.onPlayerTick(p);
                     p.teleportTo(sLevel, from.x + 400.0D, from.y, from.z, p.getYRot(), p.getXRot());
                     playerMoved = p.getX() - from.x;
                     FoxFollow.onPlayerTick(p);
                     if (fixtureOk) {
                        distDetect = (double)testFox.distanceTo(p);
                        detected = distDetect <= 8.0D;
                     }

                     pulled = FoxFollow.pull(p, false);
                     if (fixtureOk) {
                        distPull = (double)testFox.distanceTo(p);
                        detected = detected || distPull <= 8.0D;
                     }
                  } finally {
                     p.teleportTo(sLevel, from.x, from.y, from.z, p.getYRot(), p.getXRot());
                     FoxFollow.onPlayerTick(p);
                     if (boundBackup != null && !boundBackup.isEmpty()) {
                        p.getPersistentData().putString("jiuwei:bound_fox", boundBackup);
                     } else {
                        p.getPersistentData().remove("jiuwei:bound_fox");
                     }

                  }

                  double distDim = -1.0D;
                  boolean dimOk = false;
                  ServerLevel nether = p.server.getLevel(Level.NETHER);
                  if (nether != null && fixtureOk) {
                     p.getPersistentData().putString("jiuwei:bound_fox", testFox.getUUID().toString());

                     try {
                        FoxFollow.onPlayerTick(p);
                        p.teleportTo(nether, 0.0D, 70.0D, 0.0D, 0.0F, 0.0F);
                        String dimAtTick = p.level().dimension().location().toString();
                        FoxFollow.onPlayerTick(p);
                        boolean dimPull = FoxFollow.pull(p, false);
                        String dimAfter = p.level().dimension().location().toString();
                        List<JiuweiFoxEntity> nFoxes = nether.getEntitiesOfClass(JiuweiFoxEntity.class, (new AABB(p.blockPosition())).inflate(600.0D));
                        LOG.info("[\u5546\u6d4b] \u8de8\u7ef4\u5ea6\u8bca\u65ad\uff1a\u73a9\u5bb6\u7ef4\u5ea6={} \u00b7 tick\u65f6\u7ef4\u5ea6={} \u00b7 \u663e\u5f0fpull={} \u00b7 \u4e0b\u754c\u4e5d\u5c3e\u6570={} \u00b7 \u4e0b\u754c\u4e5d\u5c3e\u5750\u6807={}", new Object[]{dimAfter, dimAtTick, dimPull, nFoxes.size(), nFoxes.isEmpty() ? "-" : ((JiuweiFoxEntity)nFoxes.get(0)).blockPosition().toString()});
                        JiuweiFoxEntity got = FoxFollow.peek(p);
                        if (got == null) {
                           got = FoxBinding.getBound(p);
                        }

                        if (got != null) {
                           distDim = (double)got.distanceTo(p);
                           dimOk = got.level() == nether && distDim <= 8.0D;
                        }
                     } finally {
                        p.teleportTo(sLevel, from.x, from.y, from.z, p.getYRot(), p.getXRot());
                        FoxFollow.onPlayerTick(p);
                        if (boundBackup != null && !boundBackup.isEmpty()) {
                           p.getPersistentData().putString("jiuwei:bound_fox", boundBackup);
                        } else {
                           p.getPersistentData().remove("jiuwei:bound_fox");
                        }

                     }
                  }

                  boolean movedOk = Math.abs(playerMoved - 400.0D) < 8.0D;
                  LOG.info("[\u5546\u6d4b] \u4f20\u9001\u8ddf\u968f\uff1a\u4e5d\u5c3e\u53ef\u7528={} \u00b7 \u73a9\u5bb6\u4f4d\u79fb={} \u683c \u00b7 \u81ea\u52a8\u8ddf\u968f\u540e\u8ddd\u79bb={} \u683c \u00b7 \u76f4\u63a5\u642c\u8fd0={} \u540e\u8ddd\u79bb={} \u683c \u00b7 \u8de8\u7ef4\u5ea6\u8ddd\u79bb={} \u683c \u00b7 \u5224\u5b9a={}", new Object[]{fixtureOk, fmt(playerMoved), fmt(distDetect), pulled, fmt(distPull), fmt(distDim), detected && movedOk ? (dimOk ? "\u901a\u8fc7\uff08\u542b\u8de8\u7ef4\u5ea6\uff09" : "\u901a\u8fc7\uff08\u8de8\u7ef4\u5ea6\u672a\u8fc7\uff09") : "\u4e0d\u901a\u8fc7"});
               }
            }

         }
      }
   }

   private static boolean takeMatches(List<Ingredient> list, ItemStack probe, int n) {
      for(int i = 0; i < n; ++i) {
         int hit = -1;

         for(int j = 0; j < list.size(); ++j) {
            if (((Ingredient)list.get(j)).test(probe)) {
               hit = j;
               break;
            }
         }

         if (hit < 0) {
            return false;
         }

         list.remove(hit);
      }

      return true;
   }

   private static int countBooks(ServerPlayer p) {
      int n = 0;

      for(int i = 0; i < p.getInventory().getContainerSize(); ++i) {
         ItemStack stack = p.getInventory().getItem(i);
         if (stack.getItem() instanceof UpgradeBookItem) {
            n += stack.getCount();
         }
      }

      return n;
   }

   private static String fmt(double v) {
      return String.format(Locale.ROOT, "%.1f", v);
   }

   private static void give(ServerPlayer p, Item item, int count) {
      ItemStack stack = new ItemStack(item, count);
      if (!p.getInventory().add(stack)) {
         p.drop(stack, false);
      }

   }

   private static void removeAllOf(ServerPlayer p, Item item) {
      Inventory inv = p.getInventory();

      for(int i = 0; i < inv.getContainerSize(); ++i) {
         if (inv.getItem(i).is(item)) {
            inv.setItem(i, ItemStack.EMPTY);
         }
      }

   }

   private static int discardLooseEggs(ServerPlayer p) {
      int n = 0;
      MinecraftServer server = p.getServer();
      if (server == null) {
         return 0;
      } else {
         for(ServerLevel level : server.getAllLevels()) {
            for(Entity entity : level.getAllEntities()) {
               if (entity instanceof ItemEntity) {
                  ItemEntity ie = (ItemEntity)entity;
                  if (ie.isAlive() && ie.getItem().is((Item)JiuweiMod.JIUWEI_FOX_SPAWN_EGG.get())) {
                     ie.discard();
                     ++n;
                  }
               }
            }
         }

         return n;
      }
   }

   private static boolean advancementDone(ServerPlayer p, String id) {
      MinecraftServer server = p.getServer();
      if (server == null) {
         return false;
      } else {
         Advancement adv = server.getAdvancements().getAdvancement(new ResourceLocation("jiuwei", id));
         return adv == null ? false : p.getAdvancements().getOrStartProgress(adv).isDone();
      }
   }

   private static int countOf(ServerPlayer p, Item item) {
      int n = 0;

      for(int i = 0; i < p.getInventory().getContainerSize(); ++i) {
         ItemStack stack = p.getInventory().getItem(i);
         if (stack.is(item)) {
            n += stack.getCount();
         }
      }

      return n;
   }

   private static void giveAllForLevel(ServerPlayer p, int level) {
      switch (level) {
         case 0: {
            give(p, Items.OAK_PLANKS, 10);
            give(p, Items.IRON_INGOT, 1);
            break;
         }
         case 1: {
            give(p, Items.OAK_PLANKS, 15);
            give(p, Items.LEATHER, 6);
            give(p, Items.IRON_INGOT, 3);
            break;
         }
         case 2: {
            give(p, Items.OAK_PLANKS, 20);
            give(p, Items.LEATHER, 6);
            give(p, (Item)JiuweiMod.IRON_PLATE.get(), 16);
            break;
         }
         case 3: {
         }
         case 4: {
            give(p, Items.OAK_PLANKS, 20);
            give(p, (Item)JiuweiMod.IRON_PLATE.get(), 16);
            give(p, Items.IRON_NUGGET, 64);
            if (level == 4) {
               give(p, Items.EMERALD, 10);
            }
            break;
         }
         case 5: {
            give(p, (Item)JiuweiMod.IRON_PLATE.get(), 16);
            give(p, Items.IRON_NUGGET, 64);
            give(p, Items.EMERALD, 10);
            break;
         }
         case 6: {
            give(p, (Item)JiuweiMod.IRON_PLATE.get(), 16);
            give(p, Items.EMERALD, 10);
            give(p, Items.GOLD_INGOT, 10);
            break;
         }
         case 7: {
            Wallet.add(p, 5000);
            give(p, Items.IRON_BLOCK, 1);
            give(p, Items.EMERALD, 3);
            give(p, Items.LAPIS_LAZULI, 10);
            break;
         }
         case 8: {
            Wallet.add(p, 5000);
            give(p, Items.IRON_BLOCK, 10);
            give(p, Items.EMERALD, 12);
            give(p, Items.LAPIS_LAZULI, 30);
         }
      }

   }

   private static int bagDiamonds(ServerPlayer p) {
      int n = 0;

      for(ItemStack stack : BagStore.load(p)) {
         if (stack.is(Items.DIAMOND)) {
            n += stack.getCount();
         }
      }

      return n;
   }

   private static final class ImmuneZombie extends Zombie {
      ImmuneZombie(ServerLevel level) {
         super(EntityType.ZOMBIE, level);
      }

      public boolean hurt(DamageSource source, float amount) {
         return false;
      }

      public boolean isInvulnerableTo(DamageSource source) {
         return false;
      }
   }
}
