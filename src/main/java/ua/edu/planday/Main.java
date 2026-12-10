package ua.edu.planday;

import javafx.application.Application;

import java.sql.Connection;
import java.sql.SQLException;

public class Main {
    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("console")) {
            startConsole();
            return;
        }
        Application.launch(PlanDayApp.class, args);
    }

    private static void startConsole() {
        try (Connection connection = DatabaseConnection.getConnection()) {
            ScheduleItemDao itemDao = new ScheduleItemDao(connection);
            new ConsoleMenu(new ScheduleManager(itemDao)).start();
        } catch (SQLException exception) {
            System.out.println("Не вдалося відкрити локальну базу даних.");
        }
    }
}
