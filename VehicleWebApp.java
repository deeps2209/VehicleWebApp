import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class VehicleWebApp {

    // 1. OOP Abstract Base Class
    static abstract class Vehicle {
        private String registrationNo;
        private String model;
        private String ownerName;
        private double mileageKm;
        private String status; // Active, Charging/Refueling, Maintenance

        public Vehicle(String registrationNo, String model, String ownerName, double mileageKm, String status) {
            this.registrationNo = registrationNo;
            this.model = model;
            this.ownerName = ownerName;
            this.mileageKm = mileageKm;
            this.status = status;
        }

        public String getRegistrationNo() { return registrationNo; }
        public String getModel() { return model; }
        public String getOwnerName() { return ownerName; }
        public double getMileageKm() { return mileageKm; }
        public String getStatus() { return status; }

        public abstract String getType();
        public abstract double getEnergyLevel(); // Battery % or Fuel %
        public abstract double calculateRemainingRange();
        public abstract String getDiagnosticNote();

        public String toJson() {
            return String.format(
                "{\"registrationNo\":\"%s\",\"type\":\"%s\",\"model\":\"%s\",\"ownerName\":\"%s\",\"mileageKm\":%.1f,\"energyLevel\":%.1f,\"remainingRange\":%.1f,\"status\":\"%s\",\"diagnostic\":\"%s\"}",
                escape(registrationNo), escape(getType()), escape(model), escape(ownerName),
                mileageKm, getEnergyLevel(), calculateRemainingRange(), escape(status), escape(getDiagnosticNote())
            );
        }

        protected String escape(String s) {
            return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
        }
    }

    // 2A. OOP Subclass: Electric Vehicle (EV)
    static class ElectricVehicle extends Vehicle {
        private final double batteryPercent;
        private final double maxRangeKm = 420.0;

        public ElectricVehicle(String registrationNo, String model, String ownerName, double mileageKm, double batteryPercent, String status) {
            super(registrationNo, model, ownerName, mileageKm, status);
            this.batteryPercent = Math.max(0, Math.min(100, batteryPercent));
        }

        @Override
        public String getType() { return "EV"; }

        @Override
        public double getEnergyLevel() { return batteryPercent; }

        @Override
        public double calculateRemainingRange() {
            return (batteryPercent / 100.0) * maxRangeKm;
        }

        @Override
        public String getDiagnosticNote() {
            if (batteryPercent < 20) return "Low Battery - Charge Soon";
            if ("Maintenance".equalsIgnoreCase(getStatus())) return "Battery Health Check Required";
            return "Regenerative Braking Optimal";
        }
    }

    // 2B. OOP Subclass: Fuel / Hybrid Vehicle
    static class FuelVehicle extends Vehicle {
        private final double fuelPercent;
        private final double maxRangeKm = 650.0;

        public FuelVehicle(String registrationNo, String model, String ownerName, double mileageKm, double fuelPercent, String status) {
            super(registrationNo, model, ownerName, mileageKm, status);
            this.fuelPercent = Math.max(0, Math.min(100, fuelPercent));
        }

        @Override
        public String getType() { return "Fuel"; }

        @Override
        public double getEnergyLevel() { return fuelPercent; }

        @Override
        public double calculateRemainingRange() {
            return (fuelPercent / 100.0) * maxRangeKm;
        }

        @Override
        public String getDiagnosticNote() {
            if (fuelPercent < 15) return "Low Fuel Warning";
            if (getMileageKm() > 50000) return "Oil & Filter Service Due";
            return "Engine Telemetry Normal";
        }
    }

    // 3. OOP Repository / Fleet Manager
    static class VehicleRepository {
        private final Map<String, Vehicle> fleetMap = new ConcurrentHashMap<>();

        public VehicleRepository() {
            // Seed initial Vehicle objects
            save(new ElectricVehicle("KA-01-EV-2026", "Tata Nexon EV", "Deepika S J", 12450.5, 84.0, "Active"));
            save(new FuelVehicle("KA-14-MH-4812", "Mahindra XUV700", "Rohan Kulkarni", 34200.0, 62.0, "Active"));
            save(new ElectricVehicle("KA-05-EV-9011", "MG ZS EV", "Aarav Sharma", 18900.0, 16.0, "Charging"));
            save(new FuelVehicle("KA-03-AB-7731", "Hyundai Creta", "Diya Nair", 54100.0, 45.0, "Maintenance"));
        }

        public Collection<Vehicle> findAll() {
            return fleetMap.values();
        }

        public void save(Vehicle vehicle) {
            fleetMap.put(vehicle.getRegistrationNo().toUpperCase(), vehicle);
        }

        public boolean delete(String regNo) {
            return fleetMap.remove(regNo.toUpperCase()) != null;
        }
    }

    private static final VehicleRepository repository = new VehicleRepository();

    // 4. Embedded Web Server & REST API
    public static void main(String[] args) throws IOException {
        int port = 8080;
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);

        server.createContext("/", exchange -> {
            if ("GET".equals(exchange.getRequestMethod())) {
                sendResponse(exchange, 200, "text/html; charset=UTF-8", getHtmlPage());
            } else {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
            }
        });

        server.createContext("/api/vehicles", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();

            if ("GET".equals(method)) {
                String jsonArray = repository.findAll().stream()
                        .map(Vehicle::toJson)
                        .collect(Collectors.joining(",", "[", "]"));
                sendResponse(exchange, 200, "application/json", jsonArray);

            } else if ("POST".equals(method)) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Vehicle v = parseVehicleJson(body);
                if (v != null && !v.getRegistrationNo().isBlank()) {
                    repository.save(v);
                    sendResponse(exchange, 201, "application/json", v.toJson());
                } else {
                    sendResponse(exchange, 400, "application/json", "{\"error\":\"Invalid Vehicle Data\"}");
                }

            } else if ("DELETE".equals(method)) {
                String[] parts = path.split("/");
                if (parts.length == 4) {
                    boolean removed = repository.delete(parts[3]);
                    sendResponse(exchange, removed ? 200 : 404, "application/json", "{\"deleted\":" + removed + "}");
                } else {
                    sendResponse(exchange, 400, "application/json", "{\"error\":\"Missing Registration No\"}");
                }
            } else {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
            }
        });

        server.setExecutor(null);
        server.start();
        System.out.println("Smart Vehicle Server running at http://localhost:" + port);
    }

    private static void sendResponse(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static Vehicle parseVehicleJson(String json) {
        String regNo = extractJsonField(json, "registrationNo");
        String type = extractJsonField(json, "type");
        String model = extractJsonField(json, "model");
        String owner = extractJsonField(json, "ownerName");
        String status = extractJsonField(json, "status");
        try {
            double mileage = Double.parseDouble(extractJsonField(json, "mileageKm"));
            double energy = Double.parseDouble(extractJsonField(json, "energyLevel"));
            if ("EV".equalsIgnoreCase(type)) {
                return new ElectricVehicle(regNo, model, owner, mileage, energy, status);
            } else {
                return new FuelVehicle(regNo, model, owner, mileage, energy, status);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static String extractJsonField(String json, String key) {
        Pattern pattern = Pattern.compile("\"" + key + "\"\\s*:\\s*\"?([^\",}]+)\"?");
        Matcher matcher = pattern.matcher(json);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    // 5. Web Frontend Dashboard
    private static String getHtmlPage() {
        return """
        <!DOCTYPE html>
        <html lang="en">
        <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <title>Smart Vehicle Management System (Java OOP)</title>
            <style>
                body { font-family: 'Segoe UI', sans-serif; background: #0f172a; margin: 0; padding: 28px; color: #f8fafc; }
                .container { max-width: 1120px; margin: auto; background: #1e293b; padding: 26px; border-radius: 12px; box-shadow: 0 8px 24px rgba(0,0,0,0.35); }
                h2 { margin-top: 0; color: #38bdf8; }
                .stats { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 14px; margin-bottom: 20px; }
                .stat-card { background: #0f172a; padding: 14px 18px; border-radius: 8px; border-left: 4px solid #38bdf8; }
                .stat-card span { font-size: 12px; color: #94a3b8; text-transform: uppercase; }
                .stat-card h3 { margin: 6px 0 0; font-size: 22px; color: #f1f5f9; }
                .form-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: 10px; margin-bottom: 16px; }
                input, select { padding: 10px; border: 1px solid #334155; border-radius: 6px; background: #0f172a; color: #f8fafc; font-size: 14px; }
                button { padding: 10px 14px; border: none; border-radius: 6px; cursor: pointer; font-weight: 600; }
                .btn-save { background: #0284c7; color: #fff; }
                .btn-save:hover { background: #0369a1; }
                .btn-edit { background: #f59e0b; color: #000; margin-right: 5px; padding: 6px 10px; }
                .btn-del { background: #ef4444; color: #fff; padding: 6px 10px; }
                .search-bar { width: 100%; box-sizing: border-box; margin-bottom: 14px; }
                table { width: 100%; border-collapse: collapse; font-size: 14px; }
                th, td { text-align: left; padding: 12px 10px; border-bottom: 1px solid #334155; }
                th { background: #0f172a; color: #94a3b8; }
                .badge { padding: 4px 8px; border-radius: 12px; font-size: 12px; font-weight: 600; }
                .ev { background: #065f46; color: #6ee7b7; }
                .fuel { background: #1e40af; color: #93c5fd; }
            </style>
        </head>
        <body>
            <div class="container">
                <h2>Smart Vehicle Management System</h2>

                <div class="stats">
                    <div class="stat-card"><span>Total Fleet</span><h3 id="statTotal">0</h3></div>
                    <div class="stat-card"><span>Electric Vehicles</span><h3 id="statEv">0</h3></div>
                    <div class="stat-card"><span>Active Vehicles</span><h3 id="statActive">0</h3></div>
                    <div class="stat-card"><span>Avg Est. Range</span><h3 id="statRange">0 km</h3></div>
                </div>

                <form id="vehicleForm" class="form-grid">
                    <input type="text" id="registrationNo" placeholder="Reg No (e.g., KA-01-EV-1001)" required>
                    <select id="type">
                        <option value="EV">Electric (EV)</option>
                        <option value="Fuel">Fuel / Hybrid</option>
                    </select>
                    <input type="text" id="model" placeholder="Vehicle Model" required>
                    <input type="text" id="ownerName" placeholder="Owner / Driver Name" required>
                    <input type="number" id="mileageKm" step="0.1" min="0" placeholder="Odometer (km)" required>
                    <input type="number" id="energyLevel" step="1" min="0" max="100" placeholder="Battery / Fuel %" required>
                    <select id="status">
                        <option value="Active">Active</option>
                        <option value="Charging">Charging / Refueling</option>
                        <option value="Maintenance">Maintenance</option>
                    </select>
                    <button type="submit" class="btn-save">Save Vehicle</button>
                </form>

                <input type="text" id="search" class="search-bar" placeholder="Search by Reg No, Model, Owner, or Status..." onkeyup="filterTable()">

                <table>
                    <thead>
                        <tr>
                            <th>Reg No</th>
                            <th>Type</th>
                            <th>Model</th>
                            <th>Owner</th>
                            <th>Odometer</th>
                            <th>Energy / Range</th>
                            <th>Status</th>
                            <th>Smart Diagnostic</th>
                            <th>Actions</th>
                        </tr>
                    </thead>
                    <tbody id="tableBody"></tbody>
                </table>
            </div>

            <script>
                let vehicles = [];

                async function loadVehicles() {
                    const res = await fetch('/api/vehicles');
                    vehicles = await res.json();
                    updateStats(vehicles);
                    renderTable(vehicles);
                }

                function updateStats(data) {
                    document.getElementById('statTotal').innerText = data.length;
                    document.getElementById('statEv').innerText = data.filter(v => v.type === 'EV').length;
                    document.getElementById('statActive').innerText = data.filter(v => v.status === 'Active').length;
                    const avg = data.length ? (data.reduce((sum, v) => sum + v.remainingRange, 0) / data.length).toFixed(0) : 0;
                    document.getElementById('statRange').innerText = avg + ' km';
                }

                function renderTable(data) {
                    const tbody = document.getElementById('tableBody');
                    tbody.innerHTML = data.map(v => `
                        <tr>
                            <td><strong>${v.registrationNo}</strong></td>
                            <td><span class="badge ${v.type === 'EV' ? 'ev' : 'fuel'}">${v.type}</span></td>
                            <td>${v.model}</td>
                            <td>${v.ownerName}</td>
                            <td>${v.mileageKm.toLocaleString()} km</td>
                            <td>${v.energyLevel}% (~${v.remainingRange.toFixed(0)} km)</td>
                            <td>${v.status}</td>
                            <td>${v.diagnostic}</td>
                            <td>
                                <button class="btn-edit" onclick="editVehicle('${v.registrationNo}')">Edit</button>
                                <button class="btn-del" onclick="deleteVehicle('${v.registrationNo}')">Delete</button>
                            </td>
                        </tr>
                    `).join('');
                }

                document.getElementById('vehicleForm').addEventListener('submit', async (e) => {
                    e.preventDefault();
                    const payload = {
                        registrationNo: document.getElementById('registrationNo').value.trim(),
                        type: document.getElementById('type').value,
                        model: document.getElementById('model').value.trim(),
                        ownerName: document.getElementById('ownerName').value.trim(),
                        mileageKm: parseFloat(document.getElementById('mileageKm').value),
                        energyLevel: parseFloat(document.getElementById('energyLevel').value),
                        status: document.getElementById('status').value
                    };
                    await fetch('/api/vehicles', {
                        method: 'POST',
                        headers: { 'Content-Type': 'application/json' },
                        body: JSON.stringify(payload)
                    });
                    e.target.reset();
                    loadVehicles();
                });

                function editVehicle(regNo) {
                    const v = vehicles.find(item => item.registrationNo === regNo);
                    if (!v) return;
                    document.getElementById('registrationNo').value = v.registrationNo;
                    document.getElementById('type').value = v.type;
                    document.getElementById('model').value = v.model;
                    document.getElementById('ownerName').value = v.ownerName;
                    document.getElementById('mileageKm').value = v.mileageKm;
                    document.getElementById('energyLevel').value = v.energyLevel;
                    document.getElementById('status').value = v.status;
                }

                async function deleteVehicle(regNo) {
                    await fetch('/api/vehicles/' + encodeURIComponent(regNo), { method: 'DELETE' });
                    loadVehicles();
                }

                function filterTable() {
                    const q = document.getElementById('search').value.toLowerCase();
                    const filtered = vehicles.filter(v =>
                        v.registrationNo.toLowerCase().includes(q) ||
                        v.model.toLowerCase().includes(q) ||
                        v.ownerName.toLowerCase().includes(q) ||
                        v.status.toLowerCase().includes(q)
                    );
                    renderTable(filtered);
                }

                loadVehicles();
            </script>
        </body>
        </html>
        """;
    }
}