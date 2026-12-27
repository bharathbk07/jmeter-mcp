package org.qainsights.jmeter.ai.mcpserver;

import org.apache.jmeter.JMeter;
import org.apache.jmeter.gui.GuiPackage;
import javax.swing.*;
import java.awt.*;
import java.nio.file.*;

/** Native stock JMeter GUI fixture only. Drives the actual toolbar and consent dialog
 * using synthetic decisions in this disposable process; never packaged in the plugin. */
public final class GuiLocalControlFixtureMain {
    private static <T extends Component> T find(Component node,Class<T> cls,String name){
        if(cls.isInstance(node)&&(name==null||name.equals(node.getName())))return cls.cast(node);
        if(node instanceof Container c)for(Component ch:c.getComponents()){T found=find(ch,cls,name);if(found!=null)return found;}
        return null;
    }
    private static AbstractButton actionButton(Component node,String text){
        if(node instanceof AbstractButton b&&text.equals(b.getText()))return b;
        if(node instanceof Container c)for(Component ch:c.getComponents()){
            AbstractButton found=actionButton(ch,text);if(found!=null)return found;
        }
        return null;
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=2)throw new IllegalArgumentException();
        Path root=Path.of(args[0]).toRealPath(),home=root.resolve("jmeter"),plan=root.resolve("fixture/blank.jmx");
        if(!root.getFileName().toString().startsWith("gui-local-control-fixture-")
          ||!Files.readString(plan).contains("Local MCP lifecycle fixture")
          ||!Path.of(System.getProperty("user.home")).toRealPath().equals(root.resolve("home").toRealPath()))throw new IllegalArgumentException("Fixture only");
        new JMeter().start(new String[]{"-d",home.toString(),"-p",home.resolve("bin/jmeter.properties").toString(),"-t",plan.toString(),"-j",root.resolve("gui.log").toString(),"-Jjmeter.ai.mcp.server.port="+args[1]});
        SwingUtilities.invokeLater(()->{
            Timer timer=new Timer(150,e->{
                try{
                    GuiPackage gui=GuiPackage.getInstance();
                    JFrame frame=gui==null?null:gui.getMainFrame();
                    if(frame==null)return;
                    JButton button=find(frame,JButton.class,"jmeter-mcp-server-toggle");
                    if(button==null)return;
                    boolean menu=false;
                    for(int i=0;i<frame.getJMenuBar().getMenuCount();i++){
                        JMenu item=frame.getJMenuBar().getMenu(i);
                        if(item!=null&&"MCP".equals(item.getText()))menu=true;
                    }
                    Path ready=root.resolve("ready.txt");
                    Files.writeString(ready,button.getAccessibleContext().getAccessibleName()+"\nstate="+button.getClientProperty("mcp.state")+"\ntooltip="+button.getToolTipText()+"\niconOnly="+(button.getText()==null||button.getText().isEmpty())+"\nsize="+button.getWidth()+"x"+button.getHeight()+"\nmenu="+menu+"\nrunning="+FeatherWandMcpServer.isRunning()+"\nlocal="+FeatherWandMcpServer.isLocalSessionMode());
                    Path command=root.resolve("command.txt");
                    if(Files.isRegularFile(command)&&button.isEnabled()){
                        String v=Files.readString(command).trim();Files.delete(command);
                        if(v.equals("start")&&!FeatherWandMcpServer.isRunning()||v.equals("stop")&&FeatherWandMcpServer.isRunning())button.doClick();
                    }
                    Path capture=root.resolve("capture.txt");
                    if(Files.isRegularFile(capture)){
                        Files.delete(capture);
                        Container view=frame.getContentPane();
                        java.awt.image.BufferedImage img=new java.awt.image.BufferedImage(view.getWidth(),view.getHeight(),java.awt.image.BufferedImage.TYPE_INT_RGB);
                        Graphics2D g=img.createGraphics();view.printAll(g);g.dispose();
                        javax.imageio.ImageIO.write(img,"png",root.resolve("capture.png").toFile());
                    }
                    // Only in the guarded disposable fixture: choose the actual native action dialog.
                    Path approval=root.resolve("approval.txt");
                    if(Files.isRegularFile(approval))for(Window w:Window.getWindows()){
                        if(w instanceof JDialog d&&d.isVisible()&&"Confirm agent action".equals(d.getTitle())){
                            String choice=Files.readString(approval).trim();
                            if(!choice.equals("Allow")&&!choice.equals("Deny"))throw new IllegalArgumentException("fixture choice");
                            AbstractButton action=actionButton(d,choice);
                            if(action!=null){Files.delete(approval);action.doClick();break;}
                        }
                    }
                    Path consent=root.resolve("consent.txt");
                    if(Files.isRegularFile(consent)){
                        for(Window w:Window.getWindows()){
                            if(w instanceof JDialog d&&d.isVisible()&&"Allow local MCP connection?".equals(d.getTitle())){
                                JOptionPane pane=find(d,JOptionPane.class,null);
                                if(pane!=null){
                                    String v=Files.readString(consent).trim();Files.delete(consent);
                                    if("deny".equals(v))pane.setValue("Deny");
                                    else if("allow".equals(v))pane.setValue("Allow this session");
                                    break;
                                }
                            }
                        }
                    }
                }catch(Exception ex){System.err.println("Fixture observer: "+ex.getClass().getSimpleName());}
            });
            timer.start();
        });
    }
}
