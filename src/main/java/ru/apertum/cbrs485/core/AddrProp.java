/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package ru.apertum.cbrs485.core;

import gnu.io.SerialPortEvent;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.Arrays;
import java.util.HashMap;
import javax.xml.bind.JAXBException;
import ru.apertum.cbrs485.core.RS485Property.Protocol;
import ru.evgenic.rxtx.serialPort.IReceiveListener;
import ru.evgenic.rxtx.serialPort.ISerialPort;
import ru.evgenic.rxtx.serialPort.RxtxSerialPort;

/**
 * Старый (legacy) способ хранения адресов табло. Оставлен для совместимости.
 *
 * @author Evgeniy Egorov
 */
public class AddrProp {

    public final RS485Property propsXml;
    private ISerialPort defPort;

    public ISerialPort getDefaultPort() {
        return defPort;
    }
    private Protocol defProtocol;

    public Protocol getdefaultProtocol() {
        return defProtocol;
    }

    final private HashMap<String, Addr> addrs = new HashMap<>();

    public HashMap<String, Addr> getAddrs() {
        return addrs;
    }

    public class Addr {

        public final String point;
        public final int addres;
        public final int position;
        public final byte arrow;

        public Addr(String point, int addres, int position, byte arrow) {
            this.point = point;
            this.addres = addres;
            this.position = position;
            this.arrow = arrow;
            port = null;
            protocol = null;
        }

        private final ISerialPort port;
        private final Protocol protocol;

        public Addr(String point, int addres, int position, byte arrow, ISerialPort port, Protocol protocol) {
            this.point = point;
            this.addres = addres;
            this.position = position;
            this.arrow = arrow;
            this.port = port;
            this.protocol = protocol;
        }

        public ISerialPort getPort() {
            return port == null ? getDefaultPort() : port;
        }

        public Protocol getProtocol() {
            // ИСПРАВЛЕНО: раньше здесь был вызов getProtocol() самого себя -> StackOverflowError
            return protocol == null ? getdefaultProtocol() : protocol;
        }

    }

    private AddrProp() {
        if (RS485Property.PROP_FILE.exists()) {
            try {
                propsXml = RS485Property.unmarshal(new FileInputStream(RS485Property.PROP_FILE));
            } catch (FileNotFoundException | JAXBException ex) {
                throw new RuntimeException(ex);
            }
            try {
                defPort = new RxtxSerialPort(propsXml.getPortName());
            } catch (Exception ex) {
                System.err.println(ex);
                throw new RuntimeException(ex);
            }
            defProtocol = propsXml.getProtocols().getDefaultPtotocol();
            defPort.setSpeed(propsXml.getSpeed());
            defPort.setDataBits(propsXml.getBits());
            defPort.setParity(propsXml.getParity() ? 1 : 0);
            defPort.setStopBits(propsXml.getStopBits());
            try {
                defPort.bind(new IReceiveListener() {

                    @Override
                    public void actionPerformed(SerialPortEvent spe, byte[] bytes) {
                        System.out.println("!!!!!!!!!!!!!!!!!!!! " + Arrays.toString(bytes));
                    }

                    @Override
                    public void actionPerformed(SerialPortEvent spe) {
                    }
                });
            } catch (Exception ex) {
                System.err.println(ex);
                throw new RuntimeException(ex);
            }
        } else {
            propsXml = null;
        }
    }

    public static AddrProp getInstanceOld() {
        return AddrPropHolder.INSTANCE;
    }

    private static class AddrPropHolder {

        private static final AddrProp INSTANCE = new AddrProp();
    }

    public Addr getAddr1(String point) {
        return addrs.get(point);
    }

    public static void main(String[] ss) throws UnsupportedEncodingException {
        String str = "Проверка кодировки: талон А001, окно 3.";
        String str1 = URLEncoder.encode(str, "utf-8");
        String str2 = URLDecoder.decode(str1, "utf-8");
        System.out.println(str);
        System.out.println(str1);
        System.out.println(str2);
        if (str.equals(str2)) {
            System.out.println("OK!");
        } else {
            System.out.println("BAD :((");
        }

        System.out.println("addrs:");
        getInstanceOld().addrs.keySet().stream().forEach((string) -> {
            byte[] bb = new byte[1];
            bb[0] = getInstanceOld().getAddr1(string).arrow;
            System.out.println("- " + getInstanceOld().getAddr1(string).point
                    + "=" + getInstanceOld().getAddr1(string).addres
                    + " " + getInstanceOld().getAddr1(string).position
                    + " " + new String(bb));
        });
    }
}
