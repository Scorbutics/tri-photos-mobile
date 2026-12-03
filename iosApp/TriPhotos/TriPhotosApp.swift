import Photos
import Shared
import SwiftUI

@main
struct TriPhotosApp: App {
    var body: some Scene {
        WindowGroup { ContentView() }
    }
}

struct FolderCount: Identifiable {
    let id: String
    let count: Int
}

/// First prototype: reads the photo library and shows where each photo would go.
/// Nothing is created, moved or deleted.
@MainActor
final class PlanModel: ObservableObject {
    @Published var status = ""
    @Published var folders: [FolderCount] = []
    @Published var busy = false

    func analyse(home: GeoPoint) async {
        busy = true
        defer { busy = false }
        let access = await PHPhotoLibrary.requestAuthorization(for: .readWrite)
        guard access == .authorized || access == .limited else {
            status = "Accès aux photos refusé : autorise-le dans Réglages."
            return
        }
        status = "Lecture de la photothèque…"
        let start = Date()
        let counts = await Task.detached(priority: .userInitiated) {
            let items = PlanModel.readLibrary()
            let planner = SortPlanner(
                config: PlannerConfig(home: home, tripKm: 100, tripGapDays: 3, tripMinItems: 8),
                tripNamer: NoPlaceNames.shared)
            let plan = planner.plan(items: items)
            return Dictionary(grouping: plan, by: { $0.destination }).mapValues(\.count)
        }.value
        folders = counts.map { FolderCount(id: $0.key, count: $0.value) }
            .sorted { $0.id > $1.id }
        let total = counts.values.reduce(0, +)
        status = "\(total) photos, \(folders.count) dossiers "
            + "(\(String(format: "%.1f", Date().timeIntervalSince(start))) s)"
    }

    nonisolated static func readLibrary() -> [MediaItem] {
        let options = PHFetchOptions()
        options.sortDescriptors = [NSSortDescriptor(key: "creationDate", ascending: true)]
        let assets = PHAsset.fetchAssets(with: .image, options: options)
        var items: [MediaItem] = []
        items.reserveCapacity(assets.count)
        assets.enumerateObjects { asset, _, _ in
            let date = asset.creationDate ?? Date(timeIntervalSince1970: 0)
            // Wall-clock time in the phone's current time zone (see WallClock.kt).
            let wall = Int64(date.timeIntervalSince1970)
                + Int64(TimeZone.current.secondsFromGMT(for: date))
            let location = asset.location.map {
                GeoPoint(latitude: $0.coordinate.latitude, longitude: $0.coordinate.longitude)
            }
            // PhotoKit does not expose the camera brand; reading it means opening each
            // original. Until then, screenshots count as "no camera".
            let screenshot = asset.mediaSubtypes.contains(.photoScreenshot)
            items.append(MediaItem(
                id: asset.localIdentifier, wallClockSeconds: wall, location: location,
                hasCameraMake: !screenshot, pinnedFolder: nil, theme: nil, reviewCategory: nil))
        }
        return items
    }
}

struct ContentView: View {
    @AppStorage("homeLatitude") private var homeLatitude = ""
    @AppStorage("homeLongitude") private var homeLongitude = ""
    @StateObject private var model = PlanModel()

    private var home: GeoPoint? {
        guard let lat = Double(homeLatitude.replacingOccurrences(of: ",", with: ".")),
              let lon = Double(homeLongitude.replacingOccurrences(of: ",", with: ".")),
              abs(lat) <= 90, abs(lon) <= 180 else { return nil }
        return GeoPoint(latitude: lat, longitude: lon)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Domicile (voyages = à plus de 100 km)") {
                    TextField("Latitude, par ex. 48.8566", text: $homeLatitude)
                        .keyboardType(.numbersAndPunctuation)
                    TextField("Longitude, par ex. 2.3522", text: $homeLongitude)
                        .keyboardType(.numbersAndPunctuation)
                }
                Section {
                    Button("Préparer le plan") {
                        if let home { Task { await model.analyse(home: home) } }
                    }
                    .disabled(home == nil || model.busy)
                    if !model.status.isEmpty { Text(model.status).foregroundStyle(.secondary) }
                }
                if !model.folders.isEmpty {
                    Section("Plan (rien n'est modifié)") {
                        ForEach(model.folders) { folder in
                            HStack {
                                Text(folder.id)
                                Spacer()
                                Text("\(folder.count)").foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
            .navigationTitle("Tri photos")
        }
    }
}
