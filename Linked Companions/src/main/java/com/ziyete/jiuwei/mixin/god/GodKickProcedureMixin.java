package com.ziyete.jiuwei.mixin.god;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 屏蔽 The God 模组（modid god，作者 zeny0）里 Seraphim 的"全服踢人"。
 *
 * <p>它的 {@code net.mcreator.god.procedures.KickProcedure#execute} 在实体血量 ≤950 时
 * 会先把自己补满到 1000，然后执行
 * {@code kick @a You can't kill God, you lowlife}（见字节码里的
 * {@code Commands.performCommand}）。Seraphim 的 {@code hurt()} 第一行无条件调这个流程，
 * 所以谁碰它一下、哪怕伤害被它免疫掉，全服都会被踢下线。
 *
 * <p>这里只掐掉"执行那条指令"这一步，回血、放方块等其余行为保持原样，
 * 等于把踢人换成"假装执行成功返回 1"。
 *
 * <p>目标类属于它的模组，名字不在映射范围，且本工程没开 mixin refmap，
 * 所以整段 {@code remap = false}：生产环境（SRG 名）直接匹配
 * {@code m_230957_} = {@code performCommand(CommandSourceStack, String)}。
 * 用 {@code require = 0}＋独立的可选 mixin 配置，没装 The God 时静默跳过，不崩游戏。
 */
@Mixin(targets = "net.mcreator.god.procedures.KickProcedure")
public class GodKickProcedureMixin {

    @Redirect(
            method = "execute",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/commands/Commands;m_230957_(Lnet/minecraft/commands/CommandSourceStack;Ljava/lang/String;)I"
            ),
            remap = false,
            require = 0
    )
    private static int jiuwei$noGodKick(Commands commands, CommandSourceStack source, String command) {
        // 返回 1 = 这条指令"执行成功"，但实际什么都不做：不踢人
        return 1;
    }
}
