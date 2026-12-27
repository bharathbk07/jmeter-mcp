package io.github.bharathbk07.jmetermcp.gui;

import org.apache.jmeter.gui.plugin.MenuCreator;
import javax.swing.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.util.HexFormat;

/**
 * The only exposed JMeter service provider. The pinned, modified MIT backend is
 * private to a child loader; its original Feather Wand marker is never visible
 * through the outer plugin. JMeter's native API classes come from its loader.
 */
public final class McpMenuCreator implements MenuCreator {
    private static final String BACKEND="/META-INF/jmeter-mcp-private/backend.jar";
    private static final String DIGEST="/META-INF/jmeter-mcp-private/backend.sha256";
    private final MenuCreator delegate;
    private static volatile BackendLoader instance;
    public McpMenuCreator() {
        try {
            BackendLoader loader=backendLoader();
            Class<?> implementation=Class.forName("org.qainsights.jmeter.ai.gui.AiMenuCreator",true,loader);
            if(implementation.getClassLoader()!=loader)throw new IOException("Backend class escaped isolation");
            delegate=(MenuCreator)implementation.getConstructor().newInstance();
        } catch(Exception ex) {
            throw new IllegalStateException("Cannot initialize private JMeter MCP backend",ex);
        }
    }
    static synchronized BackendLoader backendLoader() throws Exception {
        if(instance!=null)return instance;
        Path work=Files.createTempDirectory("jmeter-mcp-private-");
        if(Files.getFileStore(work).supportsFileAttributeView("posix"))
            Files.setPosixFilePermissions(work,PosixFilePermissions.fromString("rwx------"));
        Path jar=work.resolve("backend.jar");
        boolean success=false;
        try {
            try(InputStream in=McpMenuCreator.class.getResourceAsStream(BACKEND)){
                if(in==null)throw new FileNotFoundException("Private backend missing");
                Files.copy(in,jar);
            }
            if(Files.getFileStore(jar).supportsFileAttributeView("posix"))
                Files.setPosixFilePermissions(jar,PosixFilePermissions.fromString("rw-------"));
            String expected;
            try(InputStream in=McpMenuCreator.class.getResourceAsStream(DIGEST)){
                if(in==null)throw new FileNotFoundException("Private backend digest missing");
                expected=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.US_ASCII).trim();
            }
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(InputStream in=new DigestInputStream(Files.newInputStream(jar),digest)){in.transferTo(OutputStream.nullOutputStream());}
            if(!HexFormat.of().formatHex(digest.digest()).equals(expected))throw new IOException("Private backend digest mismatch");
            BackendLoader loader=new BackendLoader(jar.toUri().toURL(),McpMenuCreator.class.getClassLoader());
            work.toFile().deleteOnExit();jar.toFile().deleteOnExit();
            Runtime.getRuntime().addShutdownHook(new Thread(()->{try{loader.close();}catch(IOException ignored){}},"jmeter-mcp-backend-close"));
            instance=loader;success=true;return loader;
        }finally{
            if(!success){Files.deleteIfExists(jar);Files.deleteIfExists(work);}
        }
    }
    @Override public JMenuItem[] getMenuItemsAtLocation(MENU_LOCATION location){return delegate.getMenuItemsAtLocation(location);}
    @Override public JMenu[] getTopLevelMenus(){return delegate.getTopLevelMenus();}
    @Override public boolean localeChanged(MenuElement element){return delegate.localeChanged(element);}
    @Override public void localeChanged(){delegate.localeChanged();}
    static final class BackendLoader extends URLClassLoader {
        BackendLoader(URL jar,ClassLoader parent){super(new URL[]{jar},parent);}
        private static boolean parentOnly(String name){
            return name.startsWith("java.")||name.startsWith("javax.swing.")||
                name.startsWith("javax.xml.")||name.startsWith("jdk.")||name.startsWith("sun.")||
                name.startsWith("com.sun.net.httpserver.")||name.startsWith("org.w3c.")||
                name.startsWith("org.xml.")||name.startsWith("org.apache.jmeter.")||
                name.startsWith("org.apache.jorphan.")||name.startsWith("org.slf4j.");
        }
        @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException {
            synchronized(getClassLoadingLock(name)){
                Class<?> result=findLoadedClass(name);
                if(result==null){
                    if(parentOnly(name))result=getParent().loadClass(name);
                    else {
                        try{result=findClass(name);}
                        catch(ClassNotFoundException e){
                            // Never silently use the installed upstream application.
                            if(name.startsWith("org.qainsights.jmeter.ai."))throw e;
                            result=getParent().loadClass(name);
                        }
                    }
                }
                if(resolve)resolveClass(result);
                return result;
            }
        }
        @Override public URL getResource(String name){
            URL local=findResource(name);
            if(local!=null||name.startsWith("org/qainsights/jmeter/ai/"))return local;
            return getParent().getResource(name);
        }
        @Override public java.util.Enumeration<URL> getResources(String name)throws IOException{
            var local=findResources(name);
            if(name.startsWith("org/qainsights/jmeter/ai/"))return local;
            // Prefer private service descriptors; JMeter native APIs stay parent-loaded.
            if(name.startsWith("META-INF/services/")&&local.hasMoreElements())return local;
            var urls=new java.util.LinkedHashSet<URL>();
            while(local.hasMoreElements())urls.add(local.nextElement());
            var parent=getParent().getResources(name);
            while(parent.hasMoreElements())urls.add(parent.nextElement());
            return java.util.Collections.enumeration(urls);
        }
    }
}
