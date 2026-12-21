package net.xiaoyu233.fml;

import net.fabricmc.loader.impl.discovery.ModCandidate;

import java.util.Comparator;
import java.util.List;

final class ModListLogger {
   private ModListLogger() {}

   static void log(List<ModCandidate> mods) {
      StringBuilder tree = new StringBuilder();
      for (ModCandidate mod : mods) {
         if (!mod.getParentMods().isEmpty()) continue;
         if (!tree.isEmpty()) tree.append('\n');
         tree.append("\t- ");
         appendMod(tree, mod, "\t");
      }

      FishLoader.LOGGER.info("Loading {} mod{}: \n{}", mods.size(), mods.size() == 1 ? "" : "s", tree);
   }

   private static void appendMod(StringBuilder tree, ModCandidate mod, String indent) {
      tree.append(mod.getId()).append(' ').append(mod.getVersion().getFriendlyString());
      if (mod.getNestedMods().isEmpty()) return;

      var children = mod.getNestedMods().stream().sorted(Comparator.comparing(ModCandidate::getId)).toList();
      for (int i = 0; i < children.size(); i++) {
         boolean last = i == children.size() - 1;
         tree.append('\n').append(indent).append(last ? "   \\-- " : "   |-- ");
         appendMod(tree, children.get(i), indent + (last ? "     " : "   | "));
      }
   }
}
