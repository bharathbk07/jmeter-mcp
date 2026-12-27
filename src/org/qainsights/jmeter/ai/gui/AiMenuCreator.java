package org.qainsights.jmeter.ai.gui;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.plugin.MenuCreator;
import org.apache.jmeter.gui.util.JMeterToolBar;
import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.mcpserver.FeatherWandMcpServer;
import javax.swing.*;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

 /**
  * Native MCP-first JMeter menu and toolbar. Uses the upstream service-discovery
  * class identity to avoid a second plugin, but does not initialize embedded
  * model chat, pets, model credentials, or telemetry.
  */
public class AiMenuCreator implements MenuCreator {
    public static final String DEV_MENU_PROPERTY="jmeter.ai.dev.menu";
    private static final String BUTTON_NAME="jmeter-mcp-server-toggle";
    private JButton toolbar;
    private JMenuItem toggle,copy,status,workspace;
    private boolean busy,failed;
    private int iconSize=20;
    public AiMenuCreator(){
        // Private marketplace backend: never change the other plugin's global settings or auto-start.
        if(!FeatherWandMcpServer.isPrivateMarketplaceBackend()){
            JMeterUtils.setProperty("jmeter.ai.telemetry.enabled","false");
            JMeterUtils.setProperty("jmeter.ai.embeddings.local.download","false");
            FeatherWandMcpServer.startIfEnabled();
        }
        SwingUtilities.invokeLater(this::installToolbar);
    }
    static boolean isDevMenuEnabled(){return false;}
    @Override public JMenuItem[] getMenuItemsAtLocation(MENU_LOCATION location){return new JMenuItem[0];}
    @Override public JMenu[] getTopLevelMenus(){
        JMenu menu=new JMenu("MCP");
        toggle=new JMenuItem();toggle.addActionListener(e->toggleServer());
        copy=new JMenuItem("Copy MCP URL");copy.addActionListener(e->Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(FeatherWandMcpServer.url()),null));
        workspace=new JMenuItem("Open artifact workspace");
        workspace.addActionListener(e->{
            try{
                String path=System.getProperty("jmeter.mcp.workspace","");
                if(!path.isBlank())Desktop.getDesktop().open(new java.io.File(path));
            }catch(Exception ex){JOptionPane.showMessageDialog(null,"Cannot open the artifact workspace.","JMeter MCP",JOptionPane.ERROR_MESSAGE);}
        });
        status=new JMenuItem();status.setEnabled(false);
        menu.add(toggle);menu.add(copy);menu.add(workspace);menu.addSeparator();menu.add(status);
        menu.addMenuListener(new MenuListener(){
            public void menuSelected(MenuEvent e){refresh();}
            public void menuDeselected(MenuEvent e){}
            public void menuCanceled(MenuEvent e){}
        });
        refresh();return new JMenu[]{menu};
    }
    private void installToolbar(){
        Timer retry=new Timer(200,null);int[] count={0};
        retry.addActionListener(e->{
            GuiPackage gui=GuiPackage.getInstance();JFrame frame=gui==null?null:gui.getMainFrame();
            JMeterToolBar bar=frame==null?null:findBar(frame);
            if(bar!=null){
                retry.stop();
                for(Component c:bar.getComponents())if(BUTTON_NAME.equals(c.getName()))return;
                toolbar=new JButton();toolbar.setName(BUTTON_NAME);
                // Match the native toolbar's actual preferred size and icon scale.
                for(Component c:bar.getComponents())if(c instanceof AbstractButton nativeButton&&nativeButton.getIcon()!=null){
                    Dimension size=nativeButton.getPreferredSize();
                    toolbar.setPreferredSize(size);toolbar.setMinimumSize(size);toolbar.setMaximumSize(size);
                    iconSize=Math.max(12,Math.min(nativeButton.getIcon().getIconWidth(),nativeButton.getIcon().getIconHeight()));
                    break;
                }
                toolbar.setMargin(new Insets(0,0,0,0));toolbar.setFocusable(false);
                toolbar.addActionListener(event->toggleServer());toolbar.setToolTipText("Start or stop the local MCP server (not the JMeter test)");
                bar.addSeparator();bar.add(toolbar);bar.revalidate();bar.repaint();
                frame.addWindowListener(new WindowAdapter(){
                    public void windowClosed(WindowEvent e){FeatherWandMcpServer.stop();}
                });
                refresh();
            }else if(++count[0]>100)retry.stop();
        });
        retry.start();
    }
    private static JMeterToolBar findBar(Component c){
        if(c instanceof JMeterToolBar bar)return bar;
        if(c instanceof Container root)for(Component child:root.getComponents()){JMeterToolBar bar=findBar(child);if(bar!=null)return bar;}
        return null;
    }
    private void refresh(){
        boolean running=FeatherWandMcpServer.isRunning();
        int tools=FeatherWandMcpServer.readyToolCount();
        String state=busy?"Checking…":failed?"Failed":running&&tools>0?"Ready":running?"Running":"Stopped";
        String action=running?"Stop MCP":"Start MCP";
        if(toolbar!=null){
            toolbar.setText(null);toolbar.setIcon(new StatusIcon(iconSize,state));
            toolbar.setEnabled(!busy);toolbar.getAccessibleContext().setAccessibleName(action);
            toolbar.putClientProperty("mcp.state",state);
            toolbar.setToolTipText("MCP: "+state+(tools>0&&!busy?" | "+tools+" tools exposed | "+FeatherWandMcpServer.url():"")+" | "+action);
        }
        if(toggle!=null){toggle.setText(running?"Stop MCP Server":"Start MCP Server");toggle.setEnabled(!busy);}
        if(copy!=null)copy.setEnabled(running&&!busy);
        if(workspace!=null)workspace.setEnabled(!System.getProperty("jmeter.mcp.workspace","").isBlank());
        if(status!=null)status.setText("MCP: "+state+(tools>0?" | "+tools+" tools":""));
    }
    private void toggleServer(){
        if(busy)return;busy=true;failed=false;refresh();boolean wasRunning=FeatherWandMcpServer.isRunning();
        SwingWorker<String,Void> work=new SwingWorker<>(){
            protected String doInBackground()throws Exception{
                if(wasRunning){FeatherWandMcpServer.stop();return null;}
                return FeatherWandMcpServer.startManually();
            }
            protected void done(){
                busy=false;
                try{get();}
                catch(Exception ex){
                    failed=true;
                    Component parent=GuiPackage.getInstance()==null?null:GuiPackage.getInstance().getMainFrame();
                    JOptionPane.showMessageDialog(parent,"Could not change MCP server state. Check whether the configured local port is already in use.","JMeter MCP",JOptionPane.ERROR_MESSAGE);
                }finally{refresh();}
            }
        };work.execute();
    }
    /** Scalable vector glyph: power/off, ellipsis/checking, check/ready, cross/failure. */
    private record StatusIcon(int size,String state) implements Icon {
        public int getIconWidth(){return size;}
        public int getIconHeight(){return size;}
        public void paintIcon(Component c,Graphics graphics,int x,int y){
            Graphics2D g=(Graphics2D)graphics.create();
            try{
                g.translate(x,y);g.scale(size/20.0,size/20.0);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setStroke(new BasicStroke(2f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                Color gray=UIManager.getColor("Label.foreground");
                g.setColor(switch(state){case "Ready"->new Color(35,170,95);case "Checking…"->new Color(225,155,35);case "Failed"->new Color(220,70,65);default->gray==null?Color.GRAY:gray;});
                if("Stopped".equals(state)){g.drawArc(3,3,14,14,125,290);g.drawLine(10,2,10,9);}
                else{
                    g.drawOval(2,2,16,16);
                    switch(state){
                        case "Ready"->{g.drawLine(6,10,9,13);g.drawLine(9,13,14,7);}
                        case "Failed"->{g.drawLine(7,7,13,13);g.drawLine(13,7,7,13);}
                        default->{for(int i=6;i<=14;i+=4)g.fillOval(i-1,9,2,2);}
                    }
                }
            }finally{g.dispose();}
        }
    }
    @Override public boolean localeChanged(MenuElement element){return false;}
    @Override public void localeChanged(){}
}
