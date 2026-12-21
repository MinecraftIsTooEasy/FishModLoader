package net.xiaoyu233.fml.mixin.service;

import net.fabricmc.loader.impl.util.UrlUtil;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.relaunch.Launch;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.launch.platform.container.ContainerHandleURI;
import org.spongepowered.asm.launch.platform.container.IContainerHandle;
import org.spongepowered.asm.logging.ILogger;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.IMixinTransformerFactory;
import org.spongepowered.asm.service.IAdviceProvider;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.service.IClassProvider;
import org.spongepowered.asm.service.IClassTracker;
import org.spongepowered.asm.service.IFeatureValidator;
import org.spongepowered.asm.service.IMixinAuditTrail;
import org.spongepowered.asm.service.IMixinInternal;
import org.spongepowered.asm.service.IMixinService;
import org.spongepowered.asm.service.ITransformer;
import org.spongepowered.asm.service.ITransformerProvider;
import org.spongepowered.asm.util.ReEntranceLock;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Collection;
import java.util.Collections;

public class MixinService implements IMixinService, IClassProvider, IClassBytecodeProvider, ITransformerProvider, IClassTracker {
   private static volatile IMixinTransformer transformer;

   private final ReEntranceLock lock;

   public MixinService() {
      lock = new ReEntranceLock(1);
   }

   @Override
   public IAdviceProvider getAdviceProvider() {
      return IAdviceProvider.GENERIC;
   }

   @Override
   public IFeatureValidator getFeatureValidator() {
      return IFeatureValidator.ALLOW_ALL;
   }

   public static IMixinTransformer getTransformer() {
      return transformer;
   }

   public byte[] getClassBytes(String name, String transformedName) throws IOException {
      return Launch.knotLoader.getRawClassBytes(name);
   }

   public byte[] getClassBytes(String name, boolean runTransformers) throws ClassNotFoundException {
      try {
         byte[] bytes = runTransformers ? Launch.knotLoader.getPreMixinClassBytes(name) : Launch.knotLoader.getRawClassBytes(name);
         if (bytes == null) throw new ClassNotFoundException(name);
         return bytes;
      } catch (IOException e) {
         throw new ClassNotFoundException(name, e);
      }
   }

   @Override
   public ClassNode getClassNode(String name) throws ClassNotFoundException, IOException {
      return getClassNode(name, true);
   }

	@Override
	public ClassNode getClassNode(String name, boolean runTransformers) throws ClassNotFoundException, IOException {
		return getClassNode(name, runTransformers, 0);
	}

	@Override
	public ClassNode getClassNode(String name, boolean runTransformers, int readerFlags) throws ClassNotFoundException, IOException {
		ClassReader reader = new ClassReader(getClassBytes(name, runTransformers));
		ClassNode node = new ClassNode();
		reader.accept(node, readerFlags);
		return node;
	}
   
   @Override
   public URL[] getClassPath() {
      // Mixin 0.7.x only uses getClassPath() to find itself; we implement CodeSource correctly,
      // so this is unnecessary.
      return new URL[0];
   }

   @Override
   public Class<?> findClass(String name) throws ClassNotFoundException {
      return Launch.knotLoader.loadIntoTarget(name);
   }

   @Override
   public Class<?> findClass(String name, boolean initialize) throws ClassNotFoundException {
      return Class.forName(name, initialize, Launch.knotLoader.getClassLoader());
   }

   @Override
   public Class<?> findAgentClass(String name, boolean initialize) throws ClassNotFoundException {
      return Class.forName(name, initialize, Launch.knotLoader.getClassLoader());
   }

   @Override
   public String getName() {
      return "Knot/FishLoader";
   }

   @Override
   public boolean isValid() {
      return true;
   }

   @Override
   public void prepare() { }

   @Override
   public MixinEnvironment.Phase getInitialPhase() {
      return MixinEnvironment.Phase.PREINIT;
   }

   @Override
   public void offer(IMixinInternal internal) {
      if (internal instanceof IMixinTransformerFactory) {
         transformer = ((IMixinTransformerFactory) internal).createTransformer();
      }
   }

   @Override
   public void init() {
   }

   @Override
   public void beginPhase() { }

   @Override
   public void checkEnv(Object bootSource) { }

   @Override
   public ReEntranceLock getReEntranceLock() {
      return lock;
   }

   @Override
   public IClassProvider getClassProvider() {
      return this;
   }

   @Override
   public IClassBytecodeProvider getBytecodeProvider() {
      return this;
   }

   @Override
   public ITransformerProvider getTransformerProvider() {
      return this;
   }

   @Override
   public IClassTracker getClassTracker() {
      return this;
   }

   @Override
   public IMixinAuditTrail getAuditTrail() {
      return null;
   }

   @Override
   public Collection<String> getPlatformAgents() {
      return Collections.singletonList("org.spongepowered.asm.launch.platform.MixinPlatformAgentDefault");
   }

   @Override
   public IContainerHandle getPrimaryContainer() {
      return new ContainerHandleURI(UrlUtil.LOADER_CODE_SOURCE.toUri());
   }

   @Override
   public Collection<IContainerHandle> getMixinContainers() {
      return Collections.emptyList();
   }

   @Override
   public InputStream getResourceAsStream(String name) {
      return Launch.knotLoader.getClassLoader().getResourceAsStream(name);
   }

   @Override
   public void registerInvalidClass(String className) { }

   @Override
   public boolean isClassLoaded(String className) {
      return Launch.knotLoader.isClassLoaded(className);
   }

   @Override
   public String getClassRestrictions(String className) {
      return "";
   }

   @Override
   public Collection<ITransformer> getTransformers() {
      return Collections.emptyList();
   }

   @Override
   public Collection<ITransformer> getDelegatedTransformers() {
      return Collections.emptyList();
   }

   @Override
   public void addTransformerExclusion(String name) { }

   @Override
   public String getSideName() {
      return FishLoader.getEnvironmentType().name();
   }

   @Override
   public MixinEnvironment.CompatibilityLevel getMinCompatibilityLevel() {
      return MixinEnvironment.CompatibilityLevel.JAVA_25;
   }

   @Override
   public MixinEnvironment.CompatibilityLevel getMaxCompatibilityLevel() {
      return MixinEnvironment.CompatibilityLevel.JAVA_25;
   }

   @Override
   public ILogger getLogger(String name) {
      return MixinLogger.get(name);
   }
}
