package com.example.companionbot.build;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.task.ChopTask;
import com.example.companionbot.task.Priority;
import com.example.companionbot.task.Task;
import com.example.companionbot.util.Crafter;

/** Шаг 1 постройки: хватает ли материалов. Если нет — честно сообщает, чего и сколько не хватает. */
public class CheckMaterialsTask extends Task {
    private final BuildSession s;
    private final boolean retried;

    public CheckMaterialsTask(CompanionEntity bot, BuildSession s, boolean retried) {
        super(bot, Priority.COMMAND);
        this.s = s;
        this.retried = retried;
        this.quiet = true;
    }

    @Override public String describe() { return "проверяю материалы для «" + s.bp.ru + "»"; }

    @Override public String startMessage() { return null; }

    @Override
    protected Status run() {
        if (!retried) bot.say("Планирую постройку «" + s.bp.ru + "»: проверяю материалы…");
        BuildSession.Mat original = s.mat;
        int struct = s.bp.structCount();
        int woodExtra = (s.bp.count(Blueprint.Role.DOOR) > 0 ? 6 : 0) + (s.bp.count(Blueprint.Role.CHEST) > 0 ? 8 : 0);
        int haveWood = Crafter.woodUnits(bot);
        int haveStone = Materials.stoneCount(bot);

        if (!s.matChosenByUser) {
            int shortWood = Math.max(0, struct + woodExtra - haveWood);
            int shortStone = Math.max(0, struct - haveStone) + Math.max(0, woodExtra - haveWood);
            s.mat = shortStone < shortWood ? BuildSession.Mat.STONE : BuildSession.Mat.WOOD;
        }
        boolean wood = s.mat == BuildSession.Mat.WOOD;
        int needWood = (wood ? struct : 0) + woodExtra;
        int shortWood = Math.max(0, needWood - haveWood);
        int shortStone = wood ? 0 : Math.max(0, struct - haveStone);

        if (shortWood == 0 && shortStone == 0) {
            s.noBed = s.bp.count(Blueprint.Role.BED) > 0 && Materials.bed(bot).isEmpty();
            s.noWindows = s.bp.count(Blueprint.Role.WINDOW) > 0 && !Materials.hasGlass(bot);
            s.noTorches = s.bp.count(Blueprint.Role.TORCH) > 0 && !Crafter.hasTorchMaterials(bot);
            StringBuilder sb = new StringBuilder("Материалов достаточно (" + s.mat.ru + " «" + s.bp.ru + "», ~" + struct + " блоков)");
            if (s.noBed) sb.append("; кровати нет — её не будет");
            if (s.noWindows) sb.append("; стекла нет — окна останутся проёмами");
            if (s.noTorches) sb.append("; факелов не из чего сделать — без освещения");
            sb.append(". Ищу площадку.");
            bot.say(sb.toString());
            return Status.SUCCESS;
        }

        StringBuilder sb = new StringBuilder("Не хватает материалов для «" + s.bp.ru + "» (" + s.mat.ru + "). ");
        if (wood) {
            sb.append("Нужно ≈").append(needWood).append(" досок (дверь и сундук включены), у меня ").append(haveWood)
                    .append(" (брёвна считаю как 4 доски). Не хватает ≈").append(shortWood).append(" досок = ≈")
                    .append((int) Math.ceil(shortWood / 4.0)).append(" брёвен. ");
            sb.append("Скажи «сруби ").append((int) Math.ceil(shortWood / 4.0)).append(" дубов» или положи материалы мне в инвентарь (Shift+ПКМ).");
        } else {
            sb.append("Нужно ").append(struct).append(" булыжника, у меня ").append(haveStone).append(": не хватает ").append(shortStone).append(". ");
            if (woodExtra > haveWood) sb.append("Ещё нужно ≈").append(woodExtra - haveWood).append(" досок на дверь/сундук. ");
            sb.append("Скажи «добудь ").append(shortStone).append(" камня».");
        }
        if (!wood || s.matChosenByUser) {
            // подсказать альтернативу
            int altShort = wood ? Math.max(0, struct - haveStone) : Math.max(0, struct + woodExtra - haveWood);
            sb.append(" (Для варианта «").append(wood ? "каменный" : "деревянный").append("» не хватает ≈").append(altShort).append(".)");
        }

        // высокая самостоятельность: сам нарубит нужное дерево и перепроверит
        if (BotConfig.get().autonomy >= 3 && wood && !retried && shortWood > 0) {
            int logs = (int) Math.ceil(shortWood / 4.0) + 1;
            bot.say(sb + " Самостоятельность высокая — сначала нарублю ≈" + logs + " брёвен.");
            ChopTask chop = new ChopTask(bot, "any", logs, false);
            chop.quiet = true;
            bot.tasks().enqueueNext(new CheckMaterialsTask(bot, s, true));
            bot.tasks().enqueueNext(chop);
            s.mat = original;
            return Status.SUCCESS;
        }
        result = sb.toString();
        return Status.FAILED;
    }
}
