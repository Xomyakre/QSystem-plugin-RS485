package ru.apertum.cbrs485.test;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import ru.apertum.cbrs485.core.Event;
import ru.apertum.cbrs485.core.RS485Property;
import ru.apertum.cbrs485.core.RS485Property.Operator;
import ru.apertum.cbrs485.core.protocols.Pr9800;
import ru.apertum.qsystem.common.CustomerState;
import ru.evgenic.rxtx.serialPort.ISerialPort;

/**
 * Вкладка «PR9800 3 секции».
 *
 * 1. Сценарий по окну — тот же путь, что и плагин в QSystem: событие -> протокол окна -> байты -> порт.
 * 2. Ручная отправка — на любой адрес/секцию без настройки окон.
 * 3. Перебор — по очереди зажигает номер шага на каждой паре адрес+секция,
 *    чтобы на объекте понять, как устроено многосекционное табло.
 */
public class Pr9800ScenarioPanel extends JPanel {

    public interface PortOpener {

        ISerialPort open() throws Exception;
    }

    private static final String[] TYPES = {"0 по умолч.", "1 текстовый", "2 цифровой"};

    private final Supplier<RS485Property> props;
    private final PortOpener portOpener;

    // --- сценарий по окну ---
    private final JComboBox<String> cbPoint = new JComboBox<>();
    private final JTextField tfTicket = new JTextField("А001", 6);
    private final JSpinner spDelay = spinner(5, 1, 60);

    // --- ручная отправка ---
    private final JSpinner spAddr = spinner(1, 0, 65535);
    private final JSpinner spDisp = spinner(0, 0, 63);
    private final JComboBox<String> cbType = new JComboBox<>(TYPES);
    private final JCheckBox chResend = new JCheckBox("RESEND");
    private final JCheckBox chBlink = new JCheckBox("мигать");
    private final JTextField tfDiagText = new JTextField("888", 6);
    private final JSpinner spBright = spinner(10, 1, 10);

    // --- перебор ---
    private final JSpinner spAddrFrom = spinner(1, 0, 255);
    private final JSpinner spAddrTo = spinner(3, 0, 255);
    private final JSpinner spDispFrom = spinner(0, 0, 63);
    private final JSpinner spDispTo = spinner(2, 0, 63);
    private final JSpinner spScanDelay = spinner(3, 1, 30);

    private final JTextArea taLog = new JTextArea(10, 40);
    private volatile boolean stop;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        final Thread t = new Thread(r, "pr9800-scenario");
        t.setDaemon(true);
        return t;
    });

    public Pr9800ScenarioPanel(Supplier<RS485Property> props, PortOpener portOpener) {
        super(new BorderLayout(0, 4));
        this.props = props;
        this.portOpener = portOpener;

        tfTicket.setToolTipText("Номер талона, который покажется на табло");
        spAddr.setToolTipText("Адрес контроллера табло (DstAddr). 65535 = всем");
        spDisp.setToolTipText("Номер дисплея (секции) внутри контроллера, 0..63");
        cbType.setToolTipText("Тип дисплея: старшие 2 бита номера дисплея");
        chResend.setToolTipText("Флаг 0x04: табло пересылает пакет по своей внутренней шине (несколько контроллеров)");
        spScanDelay.setToolTipText("Сколько секунд горит каждый шаг перебора");

        // ---------- 1. Сценарий по окну ----------
        final JButton btnRefresh = new JButton("Обновить");
        btnRefresh.setToolTipText("Обновить список окон из таблицы «Оператор <-> Табло»");
        final JButton btnInvite = new JButton("1. Вызов");
        final JButton btnWork = new JButton("2. Прием");
        final JButton btnFinish = new JButton("3. Конец");
        final JButton btnAll = new JButton("Весь сценарий");

        btnRefresh.addActionListener(e -> refreshPoints());
        btnInvite.addActionListener(e -> worker.submit(() -> send(CustomerState.STATE_INVITED)));
        btnWork.addActionListener(e -> worker.submit(() -> send(CustomerState.STATE_WORK)));
        btnFinish.addActionListener(e -> worker.submit(() -> send(CustomerState.STATE_FINISH)));
        btnAll.addActionListener(e -> worker.submit(this::runScenario));

        final JPanel secScenario = section("1. Сценарий по окну (как в QSystem)",
                row(new JLabel("Окно:"), cbPoint, btnRefresh, new JLabel("  Талон:"), tfTicket),
                row(btnInvite, btnWork, btnFinish),
                row(btnAll, new JLabel(" пауза, с:"), spDelay));

        // ---------- 2. Ручная отправка ----------
        final JButton btnSend = new JButton("Отправить");
        final JButton btnBroadcast = new JButton("Всем");
        btnBroadcast.setToolTipText("Отправить на адрес FFFF - откликнутся все табло на шине");
        final JButton btnClear = new JButton("Погасить");
        final JButton btnBright = new JButton("Яркость");

        btnSend.addActionListener(e -> worker.submit(() -> sendManual(intOf(spAddr), tfDiagText.getText())));
        btnBroadcast.addActionListener(e -> worker.submit(() -> sendManual(Pr9800.BROADCAST_ADDR, tfDiagText.getText())));
        btnClear.addActionListener(e -> worker.submit(() -> sendManual(intOf(spAddr), " ")));
        btnBright.addActionListener(e -> worker.submit(this::sendBrightness));

        final JPanel secManual = section("2. Ручная отправка (без настройки окон)",
                row(new JLabel("Адрес:"), spAddr, new JLabel("  Секция:"), spDisp, new JLabel("  Тип:"), cbType),
                row(chResend, chBlink, new JLabel("  Текст:"), tfDiagText),
                row(btnSend, btnBroadcast, btnClear, new JLabel("  "), spBright, btnBright));

        // ---------- 3. Перебор ----------
        final JButton btnScan = new JButton("Начать перебор");
        final JButton btnStop = new JButton("Стоп");
        btnScan.addActionListener(e -> worker.submit(this::runScan));
        btnStop.addActionListener(e -> stop = true);

        final JLabel hint = new JLabel("<html><small>На табло загорается <b>номер шага</b>. Смотри, какая секция "
                + "зажглась, и найди этот шаг в журнале ниже. Тип и RESEND берутся из блока 2.</small></html>");

        final JPanel secScan = section("3. Перебор: какая секция на каком адресе",
                row(new JLabel("Адрес от"), spAddrFrom, new JLabel("до"), spAddrTo,
                        new JLabel("   Секция от"), spDispFrom, new JLabel("до"), spDispTo),
                row(new JLabel("Шаг, с:"), spScanDelay, btnScan, btnStop),
                row(hint));

        final JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(secScenario);
        top.add(Box.createVerticalStrut(4));
        top.add(secManual);
        top.add(Box.createVerticalStrut(4));
        top.add(secScan);

        final JButton btnClearLog = new JButton("Очистить журнал");
        btnClearLog.addActionListener(e -> taLog.setText(""));

        taLog.setEditable(false);
        taLog.setFont(new Font("Monospaced", Font.PLAIN, 12));
        final JScrollPane spLog = new JScrollPane(taLog);
        spLog.setBorder(BorderFactory.createTitledBorder("Журнал"));

        final JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(spLog, BorderLayout.CENTER);
        bottom.add(row(btnClearLog), BorderLayout.SOUTH);

        add(new JScrollPane(top, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED) {
            @Override
            public Dimension getPreferredSize() {
                // не даем блоку настроек съесть журнал
                final Dimension d = super.getPreferredSize();
                return new Dimension(d.width, Math.min(d.height, 360));
            }
        }, BorderLayout.NORTH);
        add(bottom, BorderLayout.CENTER);

        refreshPoints();
    }

    // ---------------------------------------------------------------------
    // Компоновка
    // ---------------------------------------------------------------------

    private static JSpinner spinner(int value, int min, int max) {
        final JSpinner sp = new JSpinner(new SpinnerNumberModel(value, min, max, 1));
        final Dimension d = sp.getPreferredSize();
        sp.setPreferredSize(new Dimension(Math.max(55, Math.min(d.width, 70)), d.height));
        return sp;
    }

    /** Строка элементов слева направо, по высоте не растягивается. */
    private static JPanel row(Component... cs) {
        final JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2)) {
            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (Component c : cs) {
            p.add(c);
        }
        return p;
    }

    private static JPanel section(String title, JPanel... rows) {
        final JPanel p = new JPanel() {
            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createTitledBorder(title));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (JPanel r : rows) {
            p.add(r);
        }
        return p;
    }

    private static int intOf(JSpinner sp) {
        return ((Number) sp.getValue()).intValue();
    }

    private void refreshPoints() {
        cbPoint.removeAllItems();
        final RS485Property rsp = props.get();
        if (rsp == null) {
            return;
        }
        for (Operator o : rsp.getOperators()) {
            cbPoint.addItem(o.getPoint());
        }
    }

    private Pr9800 pr9800() {
        final RS485Property rsp = props.get();
        Pr9800 p = (rsp == null || rsp.getProtocols() == null) ? null : rsp.getProtocols().getPr9800();
        if (p == null) {
            p = new Pr9800();
        }
        return p;
    }

    // =====================================================================
    // 1. Сценарий по окну (как в QSystem)
    // =====================================================================

    private void runScenario() {
        final long delay = intOf(spDelay) * 1000L;
        try {
            send(CustomerState.STATE_INVITED);
            Thread.sleep(delay);
            send(CustomerState.STATE_WORK);
            Thread.sleep(delay);
            send(CustomerState.STATE_FINISH);
        } catch (InterruptedException ex) {
            log("Сценарий прерван");
        }
    }

    private void send(CustomerState state) {
        final RS485Property rsp = props.get();
        if (rsp == null) {
            log("Нет настроек: " + RS485Property.PROP_FILE + " не загружен");
            return;
        }
        final String point = (String) cbPoint.getSelectedItem();
        final Operator op = point == null ? null : rsp.getOperatorByPoint(point);
        if (op == null) {
            log("Окно не выбрано или его нет в таблице «Оператор <-> Табло» (нажми «Обновить»)");
            return;
        }
        final String ticket = tfTicket.getText().trim();
        final boolean clear = state == CustomerState.STATE_FINISH;
        final Event event = new Event(point, clear ? "     " : ticket, "", 0, state);
        final RS485Property.Protocol protocol = op.getNProtocol(rsp);

        String extra = "";
        if (protocol instanceof Pr9800) {
            final Pr9800 p = (Pr9800) protocol;
            extra = " секция=" + p.resolveDispNo(op) + " тип=" + p.resolveDisplayType(op) + " resend=" + p.resolveResend(op);
        }
        log("--> " + state + "  окно=" + point + " адрес=" + op.getAddressRS() + extra + " протокол=" + protocol);
        final byte[] bytes = protocol.getData(event, op, rsp);
        if (bytes == null) {
            log("    протокол ничего не вернул для " + state);
            return;
        }
        sendBytes(bytes);
    }

    // =====================================================================
    // 2. Ручная отправка
    // =====================================================================

    private void sendManual(int addr, String text) {
        final Pr9800 p = pr9800();
        final int disp = intOf(spDisp);
        final int type = cbType.getSelectedIndex();
        final boolean resend = chResend.isSelected();
        final String txt = (text == null || text.isEmpty()) ? " " : text;
        log("--> РУЧНАЯ адрес=" + addr + (addr == Pr9800.BROADCAST_ADDR ? " (всем)" : "")
                + " секция=" + disp + " тип=" + type + " resend=" + resend + " текст='" + txt + "'");
        sendBytes(p.buildOutTextPacket(addr, disp, type, resend, txt, chBlink.isSelected()));
    }

    private void sendBrightness() {
        final int addr = intOf(spAddr);
        final int lvl = intOf(spBright);
        log("--> ЯРКОСТЬ адрес=" + addr + " уровень=" + lvl);
        sendBytes(pr9800().buildBrightnessPacket(addr, lvl, chResend.isSelected()));
    }

    // =====================================================================
    // 3. Перебор
    // =====================================================================

    private void runScan() {
        stop = false;
        final Pr9800 p = pr9800();
        int a1 = intOf(spAddrFrom);
        int a2 = intOf(spAddrTo);
        int d1 = intOf(spDispFrom);
        int d2 = intOf(spDispTo);
        if (a2 < a1) {
            final int t = a1;
            a1 = a2;
            a2 = t;
        }
        if (d2 < d1) {
            final int t = d1;
            d1 = d2;
            d2 = t;
        }
        final int type = cbType.getSelectedIndex();
        final boolean resend = chResend.isSelected();
        final long delay = intOf(spScanDelay) * 1000L;

        log("=== ПЕРЕБОР: адреса " + a1 + ".." + a2 + ", секции " + d1 + ".." + d2
                + ", тип=" + type + ", resend=" + resend);
        ISerialPort port = null;
        int step = 0;
        try {
            port = portOpener.open();
            for (int a = a1; a <= a2 && !stop; a++) {
                for (int d = d1; d <= d2 && !stop; d++) {
                    step++;
                    log(String.format("    шаг %3d:  адрес=%d  секция=%d", step, a, d));
                    port.send(p.buildOutTextPacket(a, d, type, resend, String.valueOf(step), false));
                    Thread.sleep(delay);
                    // гасим, чтобы одновременно горела только одна комбинация
                    port.send(p.buildOutTextPacket(a, d, type, resend, " ", false));
                    Thread.sleep(300);
                }
            }
            log(stop ? "=== Перебор остановлен на шаге " + step : "=== Перебор завершен, шагов: " + step);
        } catch (InterruptedException ex) {
            log("=== Перебор прерван");
        } catch (Exception ex) {
            log("    ОШИБКА: " + ex);
            System.err.println(ex);
        } finally {
            free(port);
        }
    }

    // =====================================================================

    private void sendBytes(byte[] bytes) {
        logHex(bytes);
        ISerialPort port = null;
        try {
            port = portOpener.open();
            port.send(bytes);
            Thread.sleep(250);
            log("    отправлено");
        } catch (Exception ex) {
            log("    ОШИБКА: " + ex);
            System.err.println(ex);
        } finally {
            free(port);
        }
    }

    private static void free(ISerialPort port) {
        if (port != null) {
            try {
                port.free();
            } catch (Exception ex) {
                System.err.println(ex);
            }
        }
    }

    private void logHex(byte[] bytes) {
        final StringBuilder hex = new StringBuilder("    HEX: ");
        for (byte b : bytes) {
            hex.append(String.format("%02X ", b & 0xFF));
        }
        log(hex.toString());
    }

    private void log(String s) {
        System.out.println(s);
        SwingUtilities.invokeLater(() -> {
            taLog.append(s + "\n");
            taLog.setCaretPosition(taLog.getDocument().getLength());
        });
    }
}
