package ru.apertum.cbrs485.test;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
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
 * Прогоняет тот же путь, что и плагин в QSystem: событие -> протокол оператора -> байты -> COM порт.
 * Вызов: номер мигает. Начало приема: номер горит. Завершение: табло гаснет.
 *
 * Блок «Диагностика PR9800» работает без настроенных окон: шлет текст на любой адрес/дисплей,
 * а «Перебор» по очереди зажигает номер шага на каждой комбинации адрес+дисплей —
 * так на объекте видно, как устроено многосекционное табло.
 */
public class Pr9800ScenarioPanel extends JPanel {

    public interface PortOpener {

        ISerialPort open() throws Exception;
    }

    private static final String[] TYPES = {"0 - по умолч.", "1 - текстовый", "2 - цифровой"};

    private final Supplier<RS485Property> props;
    private final PortOpener portOpener;

    // --- сценарий по окну ---
    private final JComboBox<String> cbPoint = new JComboBox<>();
    private final JTextField tfTicket = new JTextField("А001", 8);
    private final JSpinner spDelay = new JSpinner(new SpinnerNumberModel(5, 1, 60, 1));

    // --- ручная диагностика ---
    private final JSpinner spAddr = new JSpinner(new SpinnerNumberModel(1, 0, 65535, 1));
    private final JSpinner spDisp = new JSpinner(new SpinnerNumberModel(0, 0, 63, 1));
    private final JComboBox<String> cbType = new JComboBox<>(TYPES);
    private final JCheckBox chResend = new JCheckBox("RESEND");
    private final JCheckBox chBlink = new JCheckBox("мигать");
    private final JTextField tfDiagText = new JTextField("888", 8);
    private final JSpinner spBright = new JSpinner(new SpinnerNumberModel(10, 1, 10, 1));

    // --- перебор ---
    private final JSpinner spAddrFrom = new JSpinner(new SpinnerNumberModel(1, 0, 255, 1));
    private final JSpinner spAddrTo = new JSpinner(new SpinnerNumberModel(3, 0, 255, 1));
    private final JSpinner spDispFrom = new JSpinner(new SpinnerNumberModel(0, 0, 63, 1));
    private final JSpinner spDispTo = new JSpinner(new SpinnerNumberModel(2, 0, 63, 1));
    private final JSpinner spScanDelay = new JSpinner(new SpinnerNumberModel(3, 1, 30, 1));

    private final JTextArea taLog = new JTextArea(15, 60);
    private volatile boolean stop;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        final Thread t = new Thread(r, "pr9800-scenario");
        t.setDaemon(true);
        return t;
    });

    public Pr9800ScenarioPanel(Supplier<RS485Property> props, PortOpener portOpener) {
        super(new BorderLayout());
        this.props = props;
        this.portOpener = portOpener;

        // ---------- строка 1: сценарий по окну ----------
        final JButton btnRefresh = new JButton("Обновить окна");
        final JButton btnInvite = new JButton("1. Вызвать");
        final JButton btnWork = new JButton("2. Начать прием");
        final JButton btnFinish = new JButton("3. Завершить");
        final JButton btnAll = new JButton("Весь сценарий");

        btnRefresh.addActionListener(e -> refreshPoints());
        btnInvite.addActionListener(e -> worker.submit(() -> send(CustomerState.STATE_INVITED)));
        btnWork.addActionListener(e -> worker.submit(() -> send(CustomerState.STATE_WORK)));
        btnFinish.addActionListener(e -> worker.submit(() -> send(CustomerState.STATE_FINISH)));
        btnAll.addActionListener(e -> worker.submit(this::runScenario));

        final JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT));
        row1.add(new JLabel("Окно:"));
        row1.add(cbPoint);
        row1.add(btnRefresh);
        row1.add(new JLabel("Талон:"));
        row1.add(tfTicket);
        row1.add(btnInvite);
        row1.add(btnWork);
        row1.add(btnFinish);
        row1.add(btnAll);
        row1.add(new JLabel("пауза, с:"));
        row1.add(spDelay);

        // ---------- строка 2: ручная отправка ----------
        final JButton btnSend = new JButton("Отправить");
        final JButton btnBroadcast = new JButton("Всем (FFFF)");
        final JButton btnClear = new JButton("Погасить");
        final JButton btnBright = new JButton("Яркость");

        btnSend.addActionListener(e -> worker.submit(() -> sendManual(intOf(spAddr), tfDiagText.getText())));
        btnBroadcast.addActionListener(e -> worker.submit(() -> sendManual(Pr9800.BROADCAST_ADDR, tfDiagText.getText())));
        btnClear.addActionListener(e -> worker.submit(() -> sendManual(intOf(spAddr), " ")));
        btnBright.addActionListener(e -> worker.submit(this::sendBrightness));

        final JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT));
        row2.add(new JLabel("Адрес:"));
        row2.add(spAddr);
        row2.add(new JLabel("Дисплей (dispNo):"));
        row2.add(spDisp);
        row2.add(new JLabel("Тип:"));
        row2.add(cbType);
        row2.add(chResend);
        row2.add(chBlink);

        final JPanel row2b = new JPanel(new FlowLayout(FlowLayout.LEFT));
        row2b.add(new JLabel("Текст:"));
        row2b.add(tfDiagText);
        row2b.add(btnSend);
        row2b.add(btnBroadcast);
        row2b.add(btnClear);
        row2b.add(new JLabel("   яркость 1..10:"));
        row2b.add(spBright);
        row2b.add(btnBright);

        // ---------- строка 3: перебор ----------
        final JButton btnScan = new JButton("Перебор");
        final JButton btnStop = new JButton("Стоп");
        btnScan.addActionListener(e -> worker.submit(this::runScan));
        btnStop.addActionListener(e -> stop = true);

        final JPanel row3 = new JPanel(new FlowLayout(FlowLayout.LEFT));
        row3.add(new JLabel("Перебор: адрес от"));
        row3.add(spAddrFrom);
        row3.add(new JLabel("до"));
        row3.add(spAddrTo);
        row3.add(new JLabel("дисплей от"));
        row3.add(spDispFrom);
        row3.add(new JLabel("до"));
        row3.add(spDispTo);
        row3.add(new JLabel("шаг, с:"));
        row3.add(spScanDelay);
        row3.add(new JLabel("(тип и RESEND - из строки выше)"));
        row3.add(btnScan);
        row3.add(btnStop);

        final JPanel diag = new JPanel(new GridLayout(0, 1));
        diag.setBorder(BorderFactory.createTitledBorder("Диагностика PR9800 (без настройки окон)"));
        diag.add(row2);
        diag.add(row2b);
        diag.add(row3);

        final JPanel top = new JPanel(new BorderLayout());
        top.add(row1, BorderLayout.NORTH);
        top.add(diag, BorderLayout.CENTER);

        taLog.setEditable(false);
        taLog.setFont(new Font("Monospaced", Font.PLAIN, 12));
        add(top, BorderLayout.NORTH);
        add(new JScrollPane(taLog), BorderLayout.CENTER);

        refreshPoints();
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
    // Сценарий по окну (как в QSystem)
    // =====================================================================

    private void runScenario() {
        final long delay = ((Integer) spDelay.getValue()) * 1000L;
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
            log("Окно не выбрано или его нет на вкладке \"Оператор<->Табло\"");
            return;
        }
        final String ticket = tfTicket.getText().trim();
        final boolean clear = state == CustomerState.STATE_FINISH;
        final Event event = new Event(point, clear ? "     " : ticket, "", 0, state);
        final RS485Property.Protocol protocol = op.getNProtocol(rsp);

        String extra = "";
        if (protocol instanceof Pr9800) {
            final Pr9800 p = (Pr9800) protocol;
            extra = " dispNo=" + p.resolveDispNo(op) + " тип=" + p.resolveDisplayType(op) + " resend=" + p.resolveResend(op);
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
    // Ручная диагностика
    // =====================================================================

    private void sendManual(int addr, String text) {
        final Pr9800 p = pr9800();
        final int disp = intOf(spDisp);
        final int type = cbType.getSelectedIndex();
        final boolean resend = chResend.isSelected();
        final String txt = (text == null || text.isEmpty()) ? " " : text;
        log("--> РУЧНАЯ адрес=" + addr + (addr == Pr9800.BROADCAST_ADDR ? " (всем)" : "")
                + " dispNo=" + disp + " тип=" + type + " resend=" + resend + " текст='" + txt + "'");
        sendBytes(p.buildOutTextPacket(addr, disp, type, resend, txt, chBlink.isSelected()));
    }

    private void sendBrightness() {
        final int addr = intOf(spAddr);
        final int lvl = intOf(spBright);
        log("--> ЯРКОСТЬ адрес=" + addr + " уровень=" + lvl);
        sendBytes(pr9800().buildBrightnessPacket(addr, lvl, chResend.isSelected()));
    }

    /**
     * По очереди зажигает номер шага (1, 2, 3...) на каждой комбинации адрес+дисплей и гасит его.
     * Смотришь на табло, какая секция загорелась, и ищешь номер шага в журнале.
     */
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

        log("=== ПЕРЕБОР: адреса " + a1 + ".." + a2 + ", дисплеи " + d1 + ".." + d2
                + ", тип=" + type + ", resend=" + resend);
        log("    На табло загорается НОМЕР ШАГА. Запиши, какая секция зажглась на каком шаге.");
        ISerialPort port = null;
        int step = 0;
        try {
            port = portOpener.open();
            for (int a = a1; a <= a2 && !stop; a++) {
                for (int d = d1; d <= d2 && !stop; d++) {
                    step++;
                    final String text = String.valueOf(step);
                    log(String.format("    шаг %3d: адрес=%d dispNo=%d", step, a, d));
                    port.send(p.buildOutTextPacket(a, d, type, resend, text, false));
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
        SwingUtilities.invokeLater(() -> taLog.append(s + "\n"));
    }
}
