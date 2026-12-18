/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package ru.apertum.cbrs485.test;

import java.awt.event.MouseEvent;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.event.TableModelEvent;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumnModel;
import javax.xml.bind.JAXBException;
import ru.apertum.cbrs485.core.RS485Property;
import ru.apertum.cbrs485.core.RS485Property.Operator;

/**
 * Таблица "Оператор <-> Табло".
 * Колонки Disp/Type/Resend/Format - персональные параметры PR9800 для окна;
 * пустое значение = брать общее из &lt;pr9800&gt;.
 *
 * @author egorov
 */
public class AddrsTableModel extends AbstractTableModel {

    private static final String[] NAMES = {
        "Окно", "Адрес", "COM", "Прот.", "Pos", "Dir",
        "Секция", "Тип", "Resend", "Формат"
    };

    /** Подсказки к заголовкам колонок (наведи мышь на заголовок). */
    private static final String[] TIPS = {
        "Номер окна (рабочего места) в QSystem",
        "Адрес контроллера табло на шине RS485 (для PR9800 обычно 1, 2, 3...)",
        "Имя COM порта для этого окна. Пусто = порт по умолчанию с вкладки «Главные»",
        "Протокол: 0 QSystem, 1 Светловод, 2 Светловод M, 3 SSI, 4 led-displays, 5 Solt, 6 Akis, 7 DoCash, 8 PR9800",
        "Позиция (для других протоколов, для PR9800 не нужно)",
        "Направление стрелки (для других протоколов, для PR9800 не нужно)",
        "PR9800: номер секции (дисплея) внутри контроллера 0..63. Пусто = общий из настроек",
        "PR9800: тип дисплея 0 по умолч., 1 текстовый, 2 цифровой. Пусто = общий",
        "PR9800: флаг RESEND - табло пересылает пакет по внутренней шине",
        "PR9800: шаблон текста, {ticket} - талон, {point} - окно. Пусто = только талон"
    };

    /** Ширина колонок в пикселях. */
    private static final int[] WIDTHS = {45, 50, 50, 42, 36, 36, 52, 36, 52, 120};

    private static final Class<?>[] CLASSES = {
        String.class, Integer.class, String.class, Integer.class, Integer.class, String.class,
        Integer.class, Integer.class, Boolean.class, String.class
    };

    /**
     * Внешний вид таблицы: фиксированная ширина колонок, горизонтальная прокрутка,
     * подсказки на заголовках. Вызывается из TestRS после setModel().
     */
    public static void setupTable(final JTable table) {
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setRowHeight(Math.max(table.getRowHeight(), 22));
        table.setFillsViewportHeight(true);
        applyWidths(table);
        // ширины слетают при пересоздании колонок - вернем их
        table.getModel().addTableModelListener(e -> {
            if (e.getFirstRow() == TableModelEvent.HEADER_ROW) {
                SwingUtilities.invokeLater(() -> applyWidths(table));
            }
        });

        final JTableHeader header = new JTableHeader(table.getColumnModel()) {
            @Override
            public String getToolTipText(MouseEvent e) {
                final int col = columnAtPoint(e.getPoint());
                if (col < 0) {
                    return null;
                }
                final int m = table.convertColumnIndexToModel(col);
                return m >= 0 && m < TIPS.length ? TIPS[m] : null;
            }
        };
        header.setReorderingAllowed(false);
        table.setTableHeader(header);
        final JScrollPane sp = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, table);
        if (sp != null) {
            sp.setColumnHeaderView(header);
            sp.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        }
    }

    private static void applyWidths(JTable table) {
        final TableColumnModel cm = table.getColumnModel();
        for (int c = 0; c < cm.getColumnCount(); c++) {
            final int m = table.convertColumnIndexToModel(c);
            if (m >= 0 && m < WIDTHS.length) {
                cm.getColumn(c).setPreferredWidth(WIDTHS[m]);
                cm.getColumn(c).setMinWidth(30);
            }
        }
    }

    final private RS485Property property;

    public AddrsTableModel(RS485Property property) {
        this.property = property;
    }

    @Override
    public int getRowCount() {
        return property.getOperators().size();
    }

    @Override
    public int getColumnCount() {
        return NAMES.length;
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        final Operator o = property.getOperators().get(rowIndex);
        switch (columnIndex) {
            case 0:
                return o.getPoint();
            case 1:
                return o.getAddressRS();
            case 2:
                return o.getComPort();
            case 3:
                return o.getProtocol();
            case 4:
                return o.getPosition();
            case 5:
                return o.getDirection();
            case 6:
                return o.getDispNo();
            case 7:
                return o.getDisplayType();
            case 8:
                return Boolean.TRUE.equals(o.getResend());
            case 9:
                return o.getFormat();
            default:
                throw new AssertionError();
        }
    }

    private static String emptyToNull(Object v) {
        if (v == null) {
            return null;
        }
        final String s = v.toString().trim();
        return s.isEmpty() ? null : s;
    }

    @Override
    public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
        final Operator o = property.getOperators().get(rowIndex);
        switch (columnIndex) {
            case 0:
                o.setPoint(emptyToNull(aValue));
                break;
            case 1:
                o.setAddressRS((Integer) aValue);
                break;
            case 2:
                o.setComPort(emptyToNull(aValue));
                break;
            case 3:
                o.setProtocol((Integer) aValue);
                break;
            case 4:
                o.setPosition((Integer) aValue);
                break;
            case 5:
                o.setDirection(emptyToNull(aValue));
                break;
            case 6:
                o.setDispNo(aValue == null ? null : Math.max(0, Math.min(63, (Integer) aValue)));
                break;
            case 7:
                o.setDisplayType(aValue == null ? null : Math.max(0, Math.min(2, (Integer) aValue)));
                break;
            case 8:
                // галочка снята - не пишем атрибут, берется общее значение из <pr9800>
                o.setResend(Boolean.TRUE.equals(aValue) ? Boolean.TRUE : null);
                break;
            case 9:
                o.setFormat(emptyToNull(aValue));
                break;
            default:
                throw new AssertionError();
        }
        save();
    }

    private void save() {
        try {
            property.marshal(new FileOutputStream(RS485Property.PROP_FILE));
        } catch (FileNotFoundException ex) {
            throw new RuntimeException("Не найден файл сохранения настроек. " + ex.toString());
        } catch (JAXBException ex) {
            throw new RuntimeException("Не удалось сохранить настройки (marshal). " + ex.toString());
        }
    }

    @Override
    public void fireTableDataChanged() {
        super.fireTableDataChanged();
        save();
    }

    @Override
    public void fireTableStructureChanged() {
        super.fireTableStructureChanged();
        save();
    }

    @Override
    public Class<?> getColumnClass(int columnIndex) {
        return CLASSES[columnIndex];
    }

    @Override
    public String getColumnName(int column) {
        return NAMES[column];
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        return true;
    }
}
