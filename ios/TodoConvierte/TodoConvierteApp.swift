import SwiftUI

@main
struct TodoConvierteApp: App {
    var body: some Scene {
        WindowGroup {
            ContentView()
                .onOpenURL { url in
                    AppState.shared.handle(url)
                }
        }
    }
}
