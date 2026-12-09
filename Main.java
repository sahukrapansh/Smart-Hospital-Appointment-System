import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class Main {
    // Java 17+ project: records, sealed interfaces and pattern matching are used below.
    record Doctor(int id, String name, String specialization, double fee) {}
    record Patient(int id, String name, int age, String phone) {}

    enum AppointmentStatus { BOOKED, CANCELLED }

    record Appointment(int id, int patientId, int doctorId, String patientName,
                       String doctorName, LocalDate date, LocalTime time,
                       double fee, AppointmentStatus status) {
        Appointment withStatus(AppointmentStatus newStatus) {
            return new Appointment(id, patientId, doctorId, patientName, doctorName,
                    date, time, fee, newStatus);
        }
    }

    sealed interface BookingResult permits BookingSuccess, BookingFailure {}
    record BookingSuccess(Appointment appointment) implements BookingResult {}
    record BookingFailure(String message) implements BookingResult {}

    static class HospitalData {
        static final List<Doctor> DOCTORS = List.of(
                new Doctor(101, "Dr. Amit", "Cardiologist", 800),
                new Doctor(102, "Dr. Priya", "Dermatologist", 600),
                new Doctor(103, "Dr. Rahul", "Neurologist", 1000),
                new Doctor(104, "Dr. Neha", "Dentist", 500),
                new Doctor(105, "Dr. Karan", "Orthopedic", 700)
        );

        // The PDF does not provide patient records, so these are sample records for testing.
        static final List<Patient> PATIENTS = List.of(
                new Patient(201, "Rahul", 24, "9876543210"),
                new Patient(202, "Priya", 28, "9876543211"),
                new Patient(203, "Aman", 22, "9876543212"),
                new Patient(204, "Sneha", 30, "9876543213"),
                new Patient(205, "Vikas", 26, "9876543214")
        );

        static final Map<Integer, Doctor> DOCTOR_MAP = Map.of(
                101, DOCTORS.get(0), 102, DOCTORS.get(1), 103, DOCTORS.get(2),
                104, DOCTORS.get(3), 105, DOCTORS.get(4));
        static final Map<Integer, Patient> PATIENT_MAP = Map.of(
                201, PATIENTS.get(0), 202, PATIENTS.get(1), 203, PATIENTS.get(2),
                204, PATIENTS.get(3), 205, PATIENTS.get(4));
    }

    static class DoctorPatientService {
        Optional<Doctor> findDoctor(int id) { return Optional.ofNullable(HospitalData.DOCTOR_MAP.get(id)); }
        Optional<Patient> findPatient(int id) { return Optional.ofNullable(HospitalData.PATIENT_MAP.get(id)); }

        void displayAllDoctors() {
            System.out.println("\n========== ALL DOCTORS ==========");
            Consumer<Doctor> printer = System.out::println;
            HospitalData.DOCTORS.forEach(printer);
        }

        void searchBySpecialization(String specialization) {
            String key = specialization.strip();
            HospitalData.DOCTORS.stream()
                    .filter(d -> d.specialization().equalsIgnoreCase(key))
                    .forEach(System.out::println);
        }

        void searchPatient(int id) {
            findPatient(id).ifPresentOrElse(
                    System.out::println,
                    () -> System.out.println("Patient not found!"));
        }

        void showDoctorsAbove600() {
            Predicate<Doctor> feeAbove600 = d -> d.fee() > 600;
            HospitalData.DOCTORS.stream().filter(feeAbove600).forEach(System.out::println);
        }

        void sortDoctorsByFee() {
            HospitalData.DOCTORS.stream()
                    .sorted(Comparator.comparingDouble(Doctor::fee))
                    .forEach(System.out::println);
        }
    }

    static class AppointmentService {
        private final List<Appointment> appointments = new ArrayList<>();
        private final AtomicInteger nextId = new AtomicInteger(5001);
        private final DoctorPatientService masterData;

        AppointmentService(DoctorPatientService masterData) { this.masterData = masterData; }

        synchronized List<Appointment> snapshot() { return List.copyOf(appointments); }

        BookingResult book(int patientId, int doctorId, LocalDate date, LocalTime time) {
            Optional<Patient> patientOpt = masterData.findPatient(patientId);
            Optional<Doctor> doctorOpt = masterData.findDoctor(doctorId);
            if (patientOpt.isEmpty()) return new BookingFailure("Invalid Patient ID!");
            if (doctorOpt.isEmpty()) return new BookingFailure("Invalid Doctor ID!");

            Patient patient = patientOpt.get();
            Doctor doctor = doctorOpt.get();
            synchronized (this) {
                boolean duplicate = appointments.stream().anyMatch(a ->
                        a.doctorId() == doctorId && a.date().equals(date)
                                && a.time().equals(time) && a.status() == AppointmentStatus.BOOKED);
                if (duplicate) return new BookingFailure("This doctor already has a booked appointment at that date and time.");

                Appointment appointment = new Appointment(nextId.getAndIncrement(), patientId,
                        doctorId, patient.name(), doctor.name(), date, time,
                        doctor.fee(), AppointmentStatus.BOOKED);
                appointments.add(appointment);
                return new BookingSuccess(appointment);
            }
        }

        synchronized Optional<Appointment> findById(int id) {
            return appointments.stream().filter(a -> a.id() == id).findFirst();
        }

        synchronized boolean cancel(int id) {
            for (int i = 0; i < appointments.size(); i++) {
                Appointment a = appointments.get(i);
                if (a.id() == id && a.status() == AppointmentStatus.BOOKED) {
                    appointments.set(i, a.withStatus(AppointmentStatus.CANCELLED));
                    return true;
                }
            }
            return false;
        }

        void displayAll() {
            List<Appointment> data = snapshot();
            if (data.isEmpty()) { System.out.println("No appointments found."); return; }
            data.forEach(System.out::println);
        }

        void displayToday() {
            LocalDate today = LocalDate.now();
            snapshot().stream().filter(a -> a.date().equals(today))
                    .forEach(System.out::println);
        }
    }

    static class ReportService {
        private final AppointmentService appointmentService;
        ReportService(AppointmentService appointmentService) { this.appointmentService = appointmentService; }

        void generateReport() {
            List<Appointment> all = appointmentService.snapshot();
            long total = all.size();
            long booked = all.stream().filter(a -> a.status() == AppointmentStatus.BOOKED).count();
            long cancelled = all.stream().filter(a -> a.status() == AppointmentStatus.CANCELLED).count();
            double revenue = all.stream().filter(a -> a.status() == AppointmentStatus.BOOKED)
                    .mapToDouble(Appointment::fee).sum();

            Map<String, Long> byDoctor = all.stream()
                    .filter(a -> a.status() == AppointmentStatus.BOOKED)
                    .collect(Collectors.groupingBy(Appointment::doctorName, Collectors.counting()));

            Optional<Map.Entry<String, Long>> topDoctor = byDoctor.entrySet().stream()
                    .max(Map.Entry.comparingByValue());

            String report = """
                    ========== HOSPITAL REPORT ==========
                    Total Appointments : %d
                    Booked Appointments: %d
                    Cancelled          : %d
                    Total Revenue      : Rs.%.2f

                    Doctor Wise Booked Appointments:
                    %s
                    Highest Appointments: %s
                    Report Generated Successfully!
                    """.formatted(total, booked, cancelled, revenue, byDoctor,
                    topDoctor.map(e -> e.getKey() + " (" + e.getValue() + ")").orElse("No data"));
            System.out.println(report);
        }

        void generateAsyncReport() {
            List<Appointment> data = appointmentService.snapshot();
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                Callable<String> statisticsTask = () -> {
                    long total = data.size();
                    long booked = data.stream().filter(a -> a.status() == AppointmentStatus.BOOKED).count();
                    long cancelled = data.stream().filter(a -> a.status() == AppointmentStatus.CANCELLED).count();
                    Map<String, Long> grouped = data.stream().filter(a -> a.status() == AppointmentStatus.BOOKED)
                            .collect(Collectors.groupingBy(Appointment::doctorName, Collectors.counting()));
                    return "Total=" + total + ", Booked=" + booked + ", Cancelled=" + cancelled + ", Doctor-wise=" + grouped;
                };
                Future<String> statisticsFuture = executor.submit(statisticsTask);

                CompletableFuture<Double> revenueFuture = CompletableFuture.supplyAsync(
                        () -> data.stream().filter(a -> a.status() == AppointmentStatus.BOOKED)
                                .mapToDouble(Appointment::fee).sum(), executor);

                CompletableFuture<Void> revenueDisplay = revenueFuture
                        .thenApply(amount -> "Total Revenue (async): Rs." + amount)
                        .thenAccept(System.out::println);

                System.out.println("\n========== ASYNC HOSPITAL REPORT ==========");
                System.out.println("Statistics (Callable/Future): " + statisticsFuture.get());
                revenueDisplay.get();
                System.out.println("Async report generated successfully!");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                System.out.println("Report generation interrupted.");
            } catch (ExecutionException e) {
                System.out.println("Could not generate report: " + e.getCause().getMessage());
            } finally {
                executor.shutdown();
            }
        }
    }

    static final Scanner sc = new Scanner(System.in);
    static final DoctorPatientService masterService = new DoctorPatientService();
    static final AppointmentService appointmentService = new AppointmentService(masterService);
    static final ReportService reportService = new ReportService(appointmentService);
    static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    static String readText(String prompt) {
        System.out.print(prompt);
        return sc.nextLine().strip();
    }

    static int readInt(String prompt) {
        while (true) {
            String value = readText(prompt);
            if (value.isBlank()) { System.out.println("Input cannot be blank."); continue; }
            try { return Integer.parseInt(value); }
            catch (NumberFormatException e) { System.out.println("Please enter a valid number."); }
        }
    }

    static void bookAppointment() {
        System.out.println("\n========== BOOK APPOINTMENT ==========");
        int patientId = readInt("Enter Patient ID: ");
        int doctorId = readInt("Enter Doctor ID: ");
        try {
            LocalDate date = LocalDate.parse(readText("Enter Date (yyyy-MM-dd): "));
            LocalTime time = LocalTime.parse(readText("Enter Time (HH:mm): "), TIME_FORMAT);
            BookingResult result = appointmentService.book(patientId, doctorId, date, time);

            // Pattern matching with sealed result type.
            if (result instanceof BookingSuccess success) {
                Appointment a = success.appointment();
                System.out.println("\n========== CONFIRMATION ==========");
                System.out.println("Appointment ID : " + a.id());
                System.out.println("Patient Name   : " + a.patientName());
                System.out.println("Doctor Name    : " + a.doctorName());
                System.out.println("Appointment    : " + a.date().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")));
                System.out.println("Time           : " + a.time());
                System.out.println("Consultation Fee: Rs." + a.fee());
                System.out.println("Status         : " + a.status());
                System.out.println("Appointment booked successfully!");
            } else if (result instanceof BookingFailure failure) {
                System.out.println(failure.message());
            }
        } catch (Exception e) {
            System.out.println("Invalid date/time. Date format: yyyy-MM-dd, Time format: HH:mm.");
        }
    }

    static void searchAppointment() {
        int id = readInt("Enter Appointment ID: ");
        appointmentService.findById(id).ifPresentOrElse(
                System.out::println, () -> System.out.println("Appointment not found!"));
    }

    static void cancelAppointment() {
        int id = readInt("Enter Appointment ID to cancel: ");
        System.out.println(appointmentService.cancel(id)
                ? "Appointment cancelled successfully!" : "Appointment not found or already cancelled.");
    }

    static void showMenu() {
        System.out.println("""
                =====================================
                   HOSPITAL APPOINTMENT MANAGEMENT
                =====================================
                1. Display All Doctors
                2. Search Doctor By Specialization
                3. Search Patient By ID
                4. Show Doctors With Fee Above Rs.600
                5. Sort Doctors By Consultation Fee
                6. Book Appointment
                7. Display All Appointments
                8. Search Appointment By ID
                9. Cancel Appointment
                10. Display Today's Appointments
                11. Generate Hospital Report
                12. Generate Async Report
                13. Exit
                """);
    }

    public static void main(String[] args) {
        // Supplier example: supplies the current date when needed.
        Supplier<LocalDate> todaySupplier = LocalDate::now;
        System.out.println("Welcome! Today is " + todaySupplier.get());

        boolean running = true;
        while (running) {
            showMenu();
            int choice = readInt("Enter Your Choice: ");
            // Switch expression (Java 14+).
            String message = switch (choice) {
                case 1 -> { masterService.displayAllDoctors(); yield ""; }
                case 2 -> { masterService.searchBySpecialization(readText("Enter specialization: ")); yield ""; }
                case 3 -> { masterService.searchPatient(readInt("Enter Patient ID: ")); yield ""; }
                case 4 -> { masterService.showDoctorsAbove600(); yield ""; }
                case 5 -> { masterService.sortDoctorsByFee(); yield ""; }
                case 6 -> { bookAppointment(); yield ""; }
                case 7 -> { appointmentService.displayAll(); yield ""; }
                case 8 -> { searchAppointment(); yield ""; }
                case 9 -> { cancelAppointment(); yield ""; }
                case 10 -> { appointmentService.displayToday(); yield ""; }
                case 11 -> { reportService.generateReport(); yield ""; }
                case 12 -> { reportService.generateAsyncReport(); yield ""; }
                case 13 -> { running = false; yield "Thank you for using Hospital Appointment Management System."; }
                default -> "Invalid choice! Please select 1-13.";
            };
            if (!message.isBlank()) System.out.println(message);
        }
        sc.close();
    }
}
