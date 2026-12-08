import Foundation
import FirebaseAuth
import FirebaseFirestore
import shared

/// O "check-in feito hoje" fica no aparelho (@AppStorage na HomeView). Depois de reinstalar o
/// app, ou com o check-in feito em outro aparelho, o cartão reaparecia na Home. Isto confere no
/// Firestore se o check-in que o cartão pediria já existe (id "TIPO_aaaa-mm-dd", o mesmo do
/// CheckInRepositoryImpl no shared) e, se existir, grava a data local. A HomeView observa as
/// mesmas chaves via @AppStorage e esconde o cartão. No máximo uma leitura por chamada.
enum CheckInDoneSync {
    private static let morningKey = "checkin_morning_done_date"
    private static let eveningKey = "checkin_evening_done_date"

    static func syncToday() {
        guard let uid = Auth.auth().currentUser?.uid else { return }
        let formatter = DateFormatter()
        formatter.dateFormat = "yyyy-MM-dd"
        let today = formatter.string(from: Date())
        let defaults = UserDefaults.standard
        let hour = Calendar.current.component(.hour, from: Date())
        guard let slot = HomeRules.shared.checkInTypeFor(
            hour: Int32(hour),
            morningDone: defaults.string(forKey: morningKey) == today,
            eveningDone: defaults.string(forKey: eveningKey) == today
        ) else { return }
        let key = slot == .morning ? morningKey : eveningKey
        let docId = "\(slot == .morning ? "MORNING" : "EVENING")_\(today)"
        Firestore.firestore().collection("checkins").document(uid)
            .collection("responses").document(docId)
            .getDocument { snapshot, _ in
                guard snapshot?.exists == true else { return }
                DispatchQueue.main.async { defaults.set(today, forKey: key) }
            }
    }
}
