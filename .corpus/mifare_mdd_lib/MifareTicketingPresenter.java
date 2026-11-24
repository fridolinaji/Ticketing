package id.mdd.mifare_mdd_lib;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.nfc.Tag;
import com.github.danielfelgar.drawreceiptlib.ReceiptBuilder;
import id.mdd.mifare_mdd_lib.model.DeductPrepaidResponse;
import id.mdd.mifare_mdd_lib.model.DiagnosticModel;
import id.mdd.mifare_mdd_lib.model.Gate;
import id.mdd.mifare_mdd_lib.model.GateName;
import id.mdd.mifare_mdd_lib.model.RefundPrepaidResponse;
import id.mdd.mifare_mdd_lib.model.Ticket;
import id.mdd.mifare_mdd_lib.model.TicketingResult;
import id.mdd.mifare_mdd_lib.model.TopupConfirmResponse;
import id.mdd.mifare_mdd_lib.model.TopupInquiryResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kotlin.Metadata;
import org.apache.http.cookie.ClientCookie;

@Metadata(d1 = {"\u0000¸\u0001\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u0002\n\u0002\b\u0002\n\u0002\u0010\u000b\n\u0002\b\u0007\n\u0002\u0010\b\n\u0002\b\u0002\n\u0002\u0018\u0002\n\u0000\n\u0002\u0010\u000e\n\u0002\b\u0005\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0010\u0007\n\u0002\b\u000b\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0010 \n\u0002\u0018\u0002\n\u0002\b\u0004\n\u0002\u0010$\n\u0002\b\u000b\n\u0002\u0018\u0002\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0018\u0002\n\u0002\b\n\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0018\u0002\n\u0002\b\u0003\n\u0002\u0018\u0002\n\u0002\b\f\n\u0002\u0018\u0002\n\u0002\b\u0003\n\u0002\u0018\u0002\n\u0002\b\u0006\n\u0002\u0018\u0002\n\u0002\b\n\n\u0002\u0018\u0002\n\u0002\b\u0004\bf\u0018\u00002\u00020\u0001J\b\u0010\u0002\u001a\u00020\u0003H&J\b\u0010\u0004\u001a\u00020\u0003H&J\b\u0010\u0005\u001a\u00020\u0006H&J\b\u0010\u0007\u001a\u00020\u0003H&J\b\u0010\b\u001a\u00020\u0003H&J\b\u0010\t\u001a\u00020\u0003H&J\b\u0010\n\u001a\u00020\u0006H&J\b\u0010\u000b\u001a\u00020\u0003H&J\u0010\u0010\f\u001a\u00020\u00032\u0006\u0010\r\u001a\u00020\u000eH&J0\u0010\u000f\u001a\u00020\u00032\u0006\u0010\u0010\u001a\u00020\u00112\u0006\u0010\u0012\u001a\u00020\u00132\u0006\u0010\u0014\u001a\u00020\u00132\u0006\u0010\u0015\u001a\u00020\u00132\u0006\u0010\u0016\u001a\u00020\u000eH&J\u0010\u0010\u0017\u001a\u00020\u00032\u0006\u0010\u0018\u001a\u00020\u0019H&J4\u0010\u001a\u001a\u00020\u00032\b\u0010\u001b\u001a\u0004\u0018\u00010\u001c2\u0006\u0010\u001d\u001a\u00020\u00132\b\u0010\u001e\u001a\u0004\u0018\u00010\u001f2\u0006\u0010 \u001a\u00020\u00062\u0006\u0010!\u001a\u00020\"H&J(\u0010#\u001a\u00020\u00032\u0006\u0010$\u001a\u00020\u000e2\u0006\u0010%\u001a\u00020\u00062\u0006\u0010&\u001a\u00020\u00062\u0006\u0010'\u001a\u00020\u0006H&J\b\u0010(\u001a\u00020\u000eH&J \u0010)\u001a\u00020\u00032\u0006\u0010*\u001a\u00020\u000e2\u0006\u0010+\u001a\u00020\u00062\u0006\u0010,\u001a\u00020\u0013H&J\b\u0010-\u001a\u00020.H&J\b\u0010/\u001a\u00020\u0013H&J\u000e\u00100\u001a\b\u0012\u0004\u0012\u00020201H&J\u0010\u00103\u001a\u00020\u00032\u0006\u00104\u001a\u00020\u000eH&J\u0010\u00103\u001a\u00020\u00032\u0006\u00105\u001a\u00020\u0013H&J,\u00103\u001a\u00020\u00032\u0006\u00105\u001a\u00020\u00132\u0006\u0010*\u001a\u00020\u000e2\u0012\u00106\u001a\u000e\u0012\u0004\u0012\u00020\u0013\u0012\u0004\u0012\u00020\u001307H&J\u0018\u00108\u001a\u00020\u00032\u0006\u00104\u001a\u00020\u000e2\u0006\u0010\u0016\u001a\u00020\u000eH&JD\u00109\u001a\u00020\u00032\u0006\u0010:\u001a\u00020\u00132\b\u0010;\u001a\u0004\u0018\u00010\u00132\b\u0010<\u001a\u0004\u0018\u00010\u00132\u0006\u0010=\u001a\u00020\u000e2\u0006\u0010$\u001a\u00020\u000e2\u0006\u0010>\u001a\u00020\u000e2\u0006\u0010\r\u001a\u00020\u000eH&J<\u00109\u001a\u00020\u00032\b\u0010;\u001a\u0004\u0018\u00010\u00132\b\u0010<\u001a\u0004\u0018\u00010\u00132\u0006\u0010?\u001a\u00020\u000e2\u0006\u0010$\u001a\u00020\u000e2\u0006\u0010>\u001a\u00020\u000e2\u0006\u0010@\u001a\u00020\u000eH&J8\u0010A\u001a\u00020\u00032\u0006\u0010;\u001a\u00020\u00132\u0006\u0010<\u001a\u00020\u00132\u0006\u0010?\u001a\u00020\u000e2\u0006\u0010$\u001a\u00020\u000e2\u0006\u0010>\u001a\u00020\u000e2\u0006\u0010@\u001a\u00020\u000eH&J \u0010B\u001a\u0012\u0012\u0004\u0012\u00020\u00130Cj\b\u0012\u0004\u0012\u00020\u0013`D2\u0006\u0010E\u001a\u00020\u0013H&Jb\u0010F\u001a\u0004\u0018\u00010G2\u0006\u0010E\u001a\u00020\u00132\u0006\u0010H\u001a\u00020\u00132\u0006\u0010I\u001a\u00020\u00132\u0006\u0010J\u001a\u00020\u00132\u0006\u0010\r\u001a\u00020\u00132\u0006\u0010K\u001a\u00020\u00132\u0006\u0010L\u001a\u00020\u00132\u0006\u0010M\u001a\u00020\u00132\u0006\u0010N\u001a\u00020\u00132\u0006\u0010O\u001a\u00020\u00132\u0006\u0010P\u001a\u00020\u0013H&Jb\u0010Q\u001a\u0004\u0018\u00010R2\u0006\u0010E\u001a\u00020\u00132\u0006\u0010H\u001a\u00020\u00132\u0006\u0010I\u001a\u00020\u00132\u0006\u0010J\u001a\u00020\u00132\u0006\u0010\r\u001a\u00020\u00132\u0006\u0010K\u001a\u00020\u00132\u0006\u0010L\u001a\u00020\u00132\u0006\u0010M\u001a\u00020\u00132\u0006\u0010N\u001a\u00020\u00132\u0006\u0010O\u001a\u00020\u00132\u0006\u0010P\u001a\u00020\u0013H&J\u0010\u0010S\u001a\u00020\u00032\u0006\u0010T\u001a\u00020UH&J\u000e\u0010V\u001a\b\u0012\u0004\u0012\u00020\u001301H&J\u0016\u0010W\u001a\u00020\u00032\f\u0010X\u001a\b\u0012\u0004\u0012\u00020Y01H&J\u0018\u0010Z\u001a\u00020\u00032\u0006\u0010[\u001a\u00020\u000e2\u0006\u0010\\\u001a\u00020\u000eH&J\u0010\u0010]\u001a\u00020\u00032\u0006\u0010^\u001a\u00020\u0006H&J\u0010\u0010_\u001a\u00020\u00032\u0006\u0010\r\u001a\u00020\u000eH&J \u0010`\u001a\u00020\u00032\u0006\u0010a\u001a\u00020\u00132\u0006\u0010b\u001a\u00020\u00132\u0006\u0010c\u001a\u00020\u0013H&J\u0012\u0010d\u001a\u00020\u00032\b\u0010e\u001a\u0004\u0018\u00010fH&J \u0010g\u001a\u0012\u0012\u0004\u0012\u00020\u000e0Cj\b\u0012\u0004\u0012\u00020\u000e`D2\u0006\u0010E\u001a\u00020\u0013H&J\u0018\u0010h\u001a\u00020\u00032\u0006\u0010:\u001a\u00020\u00132\u0006\u0010\r\u001a\u00020\u000eH&JZ\u0010i\u001a\u0004\u0018\u00010j2\u0006\u0010J\u001a\u00020\u00132\u0006\u0010M\u001a\u00020\u00132\u0006\u0010N\u001a\u00020\u00132\u0006\u0010k\u001a\u00020\u00132\u0006\u0010l\u001a\u00020\u00132\u0006\u0010m\u001a\u00020\u00132\u0006\u0010n\u001a\u00020\u00132\u0006\u0010K\u001a\u00020\u00132\u0006\u0010o\u001a\u00020\u00132\u0006\u0010H\u001a\u00020\u0013H&Jb\u0010p\u001a\u0004\u0018\u00010q2\u0006\u0010H\u001a\u00020\u00132\u0006\u0010I\u001a\u00020\u00132\u0006\u0010J\u001a\u00020\u00132\u0006\u0010\r\u001a\u00020\u00132\u0006\u0010K\u001a\u00020\u00132\u0006\u0010L\u001a\u00020\u00132\u0006\u0010O\u001a\u00020\u00132\u0006\u0010P\u001a\u00020\u00132\u0006\u0010r\u001a\u00020\u00132\u0006\u0010s\u001a\u00020\u00132\u0006\u0010t\u001a\u00020\u0013H&J&\u0010u\u001a\u00020\u00032\f\u0010v\u001a\b\u0012\u0004\u0012\u00020Y012\u0006\u0010w\u001a\u00020\u00132\u0006\u0010x\u001a\u00020\u0006H&J&\u0010y\u001a\u00020\u00032\f\u0010v\u001a\b\u0012\u0004\u0012\u00020Y012\u0006\u0010w\u001a\u00020\u00132\u0006\u0010x\u001a\u00020\u0006H&J\u0010\u0010z\u001a\u00020\u00062\u0006\u0010{\u001a\u00020|H&J\u0018\u0010}\u001a\u00020\u00032\u0006\u0010:\u001a\u00020\u00132\u0006\u0010\r\u001a\u00020\u000eH&J\u0018\u0010~\u001a\u00020\u00032\u0006\u0010e\u001a\u00020\u00132\u0006\u0010\u007f\u001a\u00020\u0013H&¨\u0006\u0080\u0001"}, d2 = {"Lid/mdd/mifare_mdd_lib/MifareTicketingPresenter;", "", "activateCard", "", "activateKey", "activateLibrary", "", "activationCard", "byPassActivation", "bypassActivateKey", "clearGate", "clearTag", "deductBalanceCard", "amount", "", "exportLog", "context", "Landroid/content/Context;", "serialNumber", "", "gateName", "date", "env", "generateImagePrint", "logo", "Landroid/graphics/Bitmap;", "generateReceiptTopup", "receiptLayout", "Lcom/github/danielfelgar/drawreceiptlib/ReceiptBuilder;", "text", "bitmapLogo", "Landroid/graphics/drawable/Drawable;", "isBluetooth", "paperWidth", "", "getAllInfoTicket", ClientCookie.VERSION_ATTR, "isCheckValidation", "isCheckMinCard", "isCheckListHistory", "getCardType", "getDebugToken", "driver", "imeiExist", "imeiIfNotExist", "getLastResult", "Lid/mdd/mifare_mdd_lib/model/TicketingResult;", "getLibraryVersion", "getProductCode", "", "Lid/mdd/mifare_mdd_lib/model/GateName;", "initEngine", "selectedEngine", "debugResponse", "initParameter", "", "initLibrary", "postPersoCard", "cardNumberInquiry", "name", "regDb", "expirityEpoch", "deposit", "expirity", "minBalance", "postPersoCardPOS", "prepaidBlockList", "Ljava/util/ArrayList;", "Lkotlin/collections/ArrayList;", "mid", "prepaidDeduct", "Lid/mdd/mifare_mdd_lib/model/DeductPrepaidResponse;", "tid", "bid", "cardNumber", "reffNo", "prevBalance", "lastBalance", "samReport", "deviceTimestamp", "requestTimestamp", "prepaidRefund", "Lid/mdd/mifare_mdd_lib/model/RefundPrepaidResponse;", "pushDataDiagnostic", "diagnosticModel", "Lid/mdd/mifare_mdd_lib/model/DiagnosticModel;", "readConfig", "redeemMultiTicket", "listTicket", "Lid/mdd/mifare_mdd_lib/model/Gate;", "redeemTicket", "gate", "quantity", "refundCard", "cashOutOnly", "refundDepositBalanceCard", "setBaseUrl", "hostTrend", "hostDolan", "hostPrepaid", "setTag", "tag", "Landroid/nfc/Tag;", "topupAmountList", "topupBalanceCard", "topupConfirm", "Lid/mdd/mifare_mdd_lib/model/TopupConfirmResponse;", "approvalCode", "paymentMethod", "paymentProvider", "transactionId", "paymentNotes", "topupInquiry", "Lid/mdd/mifare_mdd_lib/model/TopupInquiryResponse;", "username", "outletId", "persoReff", "topupTicket", "listGate", "uid", "isMulti", "topupTickets", "validateMinExpiryCard", "ticket", "Lid/mdd/mifare_mdd_lib/model/Ticket;", "voidBalanceCard", "writeLogFile", "content", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public interface MifareTicketingPresenter {
    void activateCard();

    void activateKey();

    boolean activateLibrary();

    void activationCard();

    void byPassActivation();

    void bypassActivateKey();

    boolean clearGate();

    void clearTag();

    void deductBalanceCard(int amount);

    void exportLog(Context context, String serialNumber, String gateName, String date, int env);

    void generateImagePrint(Bitmap logo);

    void generateReceiptTopup(ReceiptBuilder receiptLayout, String text, Drawable bitmapLogo, boolean isBluetooth, float paperWidth);

    void getAllInfoTicket(int version, boolean isCheckValidation, boolean isCheckMinCard, boolean isCheckListHistory);

    int getCardType();

    void getDebugToken(int driver, boolean imeiExist, String imeiIfNotExist);

    TicketingResult getLastResult();

    String getLibraryVersion();

    List<GateName> getProductCode();

    void initEngine(int selectedEngine);

    void initEngine(String debugResponse);

    void initEngine(String debugResponse, int driver, Map<String, String> initParameter);

    void initLibrary(int selectedEngine, int env);

    void postPersoCard(String name, String regDb, int expirity, int version, int deposit, int minBalance);

    void postPersoCard(String cardNumberInquiry, String name, String regDb, int expirityEpoch, int version, int deposit, int amount);

    void postPersoCardPOS(String name, String regDb, int expirity, int version, int deposit, int minBalance);

    ArrayList<String> prepaidBlockList(String mid);

    DeductPrepaidResponse prepaidDeduct(String mid, String tid, String bid, String cardNumber, String amount, String reffNo, String prevBalance, String lastBalance, String samReport, String deviceTimestamp, String requestTimestamp);

    RefundPrepaidResponse prepaidRefund(String mid, String tid, String bid, String cardNumber, String amount, String reffNo, String prevBalance, String lastBalance, String samReport, String deviceTimestamp, String requestTimestamp);

    void pushDataDiagnostic(DiagnosticModel diagnosticModel);

    List<String> readConfig();

    void redeemMultiTicket(List<Gate> listTicket);

    void redeemTicket(int gate, int quantity);

    void refundCard(boolean cashOutOnly);

    void refundDepositBalanceCard(int amount);

    void setBaseUrl(String hostTrend, String hostDolan, String hostPrepaid);

    void setTag(Tag tag);

    ArrayList<Integer> topupAmountList(String mid);

    void topupBalanceCard(String cardNumberInquiry, int amount);

    TopupConfirmResponse topupConfirm(String cardNumber, String lastBalance, String samReport, String approvalCode, String paymentMethod, String paymentProvider, String transactionId, String reffNo, String paymentNotes, String tid);

    TopupInquiryResponse topupInquiry(String tid, String bid, String cardNumber, String amount, String reffNo, String prevBalance, String deviceTimestamp, String requestTimestamp, String username, String outletId, String persoReff);

    void topupTicket(List<Gate> listGate, String uid, boolean isMulti);

    void topupTickets(List<Gate> listGate, String uid, boolean isMulti);

    boolean validateMinExpiryCard(Ticket ticket);

    void voidBalanceCard(String cardNumberInquiry, int amount);

    void writeLogFile(String tag, String content);
}
