package ua.edu.planday;

import java.sql.Connection;
import java.sql.SQLException;

public class Main {
    public static void main(String[] args) {
        startConsole();
    }

    private static void startConsole() {
        try (Connection connection = DatabaseConnection.getConnection();
             BotRunner bot = new BotRunner()) {
            ScheduleItemDao itemDao = new ScheduleItemDao(connection);
            ScheduleManager manager = new ScheduleManager(itemDao);
            CustomCategoryDao customCategoryDao = new CustomCategoryDao(connection);
            customCategoryDao.prepareTable();
            bot.start(manager, customCategoryDao);
            new ConsoleMenu(manager).start();
        } catch (SQLException exception) {
            System.out.println("Не вдалося відкрити локальну базу даних.");
        }
    }
}
