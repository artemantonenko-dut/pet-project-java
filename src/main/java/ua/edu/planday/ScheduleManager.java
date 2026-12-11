package ua.edu.planday;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

public class ScheduleManager {
    private final ScheduleStorage storage;
    private final ConflictChecker conflictChecker;

    public ScheduleManager(ScheduleItemDao itemDao) {
        this(new DatabaseStorage(itemDao), new TimeConflictChecker());
    }

    public ScheduleManager(ScheduleStorage storage, ConflictChecker conflictChecker) {
        this.storage = storage;
        this.conflictChecker = conflictChecker;
    }

    public ScheduleItem addItem(String title, LocalDate date, LocalTime startTime, int duration,
                                Category category, String note) throws SQLException {
        return addItem(title, date, startTime, duration, category, null, note);
    }

    public ScheduleItem addItem(String title, LocalDate date, LocalTime startTime, int duration,
                                Category category, String customCategory, String note) throws SQLException {
        return addItem(title, date, startTime, duration, category, customCategory, note, 0);
    }

    public ScheduleItem addItem(String title, LocalDate date, LocalTime startTime, int duration,
                                Category category, String customCategory, String note, int reminderMinutes) throws SQLException {
        validate(title, date, startTime, duration, category, customCategory, reminderMinutes);
        ScheduleItem item = new ScheduleItemBuilder()
                .title(title.trim())
                .date(date)
                .startTime(startTime)
                .durationMinutes(duration)
                .category(category)
                .customCategory(cleanCustomCategory(customCategory))
                .note(note)
                .reminderMinutes(reminderMinutes)
                .build();
        if (hasTimeConflict(item, 0)) {
            throw new IllegalArgumentException("На цей час уже є інший запис.");
        }
        return storage.save(item);
    }

    public boolean updateItem(long id, String title, LocalDate date, LocalTime startTime, int duration,
                              Category category, String note) throws SQLException {
        return updateItem(id, title, date, startTime, duration, category, null, note);
    }

    public boolean updateItem(long id, String title, LocalDate date, LocalTime startTime, int duration,
                              Category category, String customCategory, String note) throws SQLException {
        return updateItem(id, title, date, startTime, duration, category, customCategory, note, 0);
    }

    public boolean updateItem(long id, String title, LocalDate date, LocalTime startTime, int duration,
                              Category category, String customCategory, String note, int reminderMinutes) throws SQLException {
        if (storage.findById(id) == null) {
            return false;
        }
        validate(title, date, startTime, duration, category, customCategory, reminderMinutes);
        ScheduleItem item = new ScheduleItemBuilder()
                .title(title.trim())
                .date(date)
                .startTime(startTime)
                .durationMinutes(duration)
                .category(category)
                .customCategory(cleanCustomCategory(customCategory))
                .note(note)
                .reminderMinutes(reminderMinutes)
                .build();
        if (hasTimeConflict(item, id)) {
            throw new IllegalArgumentException("На цей час уже є інший запис.");
        }
        return storage.update(id, item);
    }

    public List<ScheduleItem> getItemsForDate(LocalDate date) throws SQLException {
        return storage.findByDate(date);
    }

    public List<ScheduleItem> getItemsForWeek(LocalDate anyDayOfWeek) throws SQLException {
        List<ScheduleItem> result = new ArrayList<>();
        for (int day = 0; day < 7; day++) {
            result.addAll(storage.findByDate(anyDayOfWeek.plusDays(day)));
        }
        return result;
    }

    public boolean deleteItem(long id) throws SQLException {
        return storage.delete(id);
    }

    public ScheduleItem getItemById(long id) throws SQLException {
        return storage.findById(id);
    }

    private boolean hasTimeConflict(ScheduleItem newItem, long ignoredId) throws SQLException {
        return conflictChecker.hasConflict(newItem, storage.findByDate(newItem.getDate()), ignoredId);
    }

    private void validate(String title, LocalDate date, LocalTime startTime, int duration,
                          Category category, String customCategory, int reminderMinutes) {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Назва не може бути порожньою.");
        }
        if (duration <= 0) {
            throw new IllegalArgumentException("Тривалість має бути більшою за 0.");
        }
        LocalDate today = LocalDate.now();
        if (date == null || date.isBefore(today)) {
            throw new IllegalArgumentException("Не можна створити запис на минулу дату.");
        }
        if (date.isAfter(today.plusDays(6))) {
            throw new IllegalArgumentException("Неможливо створити запис на цю дату, бо вона виходить за межі найближчих 7 днів.");
        }
        if (date.equals(today) && (startTime == null || !startTime.isAfter(LocalTime.now()))) {
            throw new IllegalArgumentException("Час початку справи на сьогодні вже минув.");
        }
        if (category == Category.CUSTOM && (customCategory == null || customCategory.isBlank())) {
            throw new IllegalArgumentException("Оберіть власну категорію.");
        }
        if (reminderMinutes < 0 || reminderMinutes > 360) {
            throw new IllegalArgumentException("Нагадування має бути від 1 до 360 хвилин.");
        }
    }

    private String cleanCustomCategory(String customCategory) {
        if (customCategory == null || customCategory.isBlank()) {
            return null;
        }
        return customCategory.trim();
    }
}
