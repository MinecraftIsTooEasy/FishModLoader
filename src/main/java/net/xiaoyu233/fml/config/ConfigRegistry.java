package net.xiaoyu233.fml.config;

import com.google.common.base.Objects;
import net.xiaoyu233.fml.FishLoader;

import java.io.File;
import java.io.IOException;

public class ConfigRegistry {
    private final File pathToConfigFile;
    private final File configFile;
    private final ConfigRoot root;
    private Runnable reloadRun = () -> {};

    public ConfigRegistry(ConfigRoot root, File pathToConfigFile) {
        this.root = root;
        this.configFile = pathToConfigFile;
        this.pathToConfigFile = new File(FishLoader.CONFIG_DIR,pathToConfigFile.toString());
    }

    public ConfigRegistry setReloadRun(Runnable reloadRun) {
        this.reloadRun = reloadRun;
        return this;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ConfigRegistry that = (ConfigRegistry) o;
        return Objects.equal(root, that.root);
    }

    public File getPathToConfigFile() {
        return pathToConfigFile;
    }

    public ConfigRoot getRoot() {
        return root;
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(root);
    }

    public void saveConfig() throws IOException {
        ConfigFile.save(pathToConfigFile.toPath(), root.write());
    }

    public void reloadConfig(){
        this.root.readFromFile(configFile);
        this.reloadRun.run();
    }
}
