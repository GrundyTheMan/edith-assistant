import UIKit
import UserNotifications
import EdithUI

/// Apple's push for camera alerts while Edith is closed (K6.2): the permission prompt, the device token and the tap. Everything else is Kotlin (ApplePush, PushRegistration).
/// While Edith is open she shows her own banner, so a push that arrives in front is not shown (no double alert); a tap on one from the lock screen opens the clips.
final class PushBridge: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate, SwiftPushRequester, SwiftOrientationRequester {
    /// Edith is portrait only, except while a camera is open full screen (the Info.plist lists landscape too, so this is what keeps the rest upright).
    private var landscapeAllowed = false

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        ApplePush.shared.requester = self
        IosOrientation.shared.requester = self
        return true
    }

    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        landscapeAllowed ? .allButUpsideDown : .portrait
    }

    /// Kotlin asks when a camera opens full screen (allowed) and when it closes (forbidden: the screen turns upright at once).
    func allowLandscape(allowed: Bool) {
        DispatchQueue.main.async {
            self.landscapeAllowed = allowed
            guard let scene = UIApplication.shared.connectedScenes.first(where: { $0 is UIWindowScene }) as? UIWindowScene else { return }
            scene.keyWindow?.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
            if !allowed { scene.requestGeometryUpdate(.iOS(interfaceOrientations: .portrait)) { _ in } }
        }
    }

    /// Kotlin asks (when the owner switches "also when closed" on, and at each launch while it is on).
    func requestPermissionAndRegister() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) { granted, _ in
            DispatchQueue.main.async {
                if granted { UIApplication.shared.registerForRemoteNotifications() } else { ApplePush.shared.onDenied() }
            }
        }
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        ApplePush.shared.onToken(hex: deviceToken.map { String(format: "%02x", $0) }.joined())
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: Error) {
        ApplePush.shared.onDenied()
    }

    /// In front: Edith shows her own alert, so nothing from Apple.
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification, withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([])
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse, withCompletionHandler completionHandler: @escaping () -> Void) {
        // The `edith` payload says what the push was about (`printer:finished`, `code:approval`, `ring:doorbell`) and, for a Code push,
        // which session (`session`); Kotlin routes the tap (ApplePush.onTapped -> pushTarget).
        let edith = response.notification.request.content.userInfo["edith"] as? [String: Any]
        ApplePush.shared.onTapped(kind: (edith?["kind"] as? String) ?? "", session: edith?["session"] as? String)
        completionHandler()
    }
}
