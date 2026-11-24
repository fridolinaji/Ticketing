package id.mdd.mifare_mdd_lib;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.nfc.Tag;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Environment;
import android.os.StrictMode;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import com.dantsu.escposprinter.EscPosPrinter;
import com.dantsu.escposprinter.EscPosPrinterSize;
import com.dantsu.escposprinter.connection.DeviceConnection;
import com.dantsu.escposprinter.connection.bluetooth.BluetoothPrintersConnections;
import com.dantsu.escposprinter.textparser.PrinterTextParserImg;
import com.github.danielfelgar.drawreceiptlib.ReceiptBuilder;
import com.google.gson.Gson;
import com.j256.ormlite.stmt.query.SimpleComparison;
import com.medicom.dudikov.mybanklibrary.dataStructure.configFlash;
import com.medicom.dudikov.mybanklibrary.mddMoneyLib;
import com.medicom.dudikov.mybanklibrary.nativeLib;
import com.medicom.dudikov.mybanklibrary.readerLib;
import com.medicom.organicdrv.OrganicDriver;
import com.medicom.organicdrv.utilsLib;
import com.sunmi.peripheral.printer.InnerPrinterCallback;
import com.sunmi.peripheral.printer.InnerPrinterManager;
import com.sunmi.peripheral.printer.SunmiPrinterService;
import id.mdd.mifare_mdd_lib.model.DeductPrepaidRequest;
import id.mdd.mifare_mdd_lib.model.DeductPrepaidResponse;
import id.mdd.mifare_mdd_lib.model.DiagnosticModel;
import id.mdd.mifare_mdd_lib.model.Gate;
import id.mdd.mifare_mdd_lib.model.GateName;
import id.mdd.mifare_mdd_lib.model.KeyRequest;
import id.mdd.mifare_mdd_lib.model.PrepaidBlockListRequest;
import id.mdd.mifare_mdd_lib.model.RefundPrepaidRequest;
import id.mdd.mifare_mdd_lib.model.RefundPrepaidResponse;
import id.mdd.mifare_mdd_lib.model.Ticket;
import id.mdd.mifare_mdd_lib.model.TicketingResult;
import id.mdd.mifare_mdd_lib.model.TopupAmountListRequest;
import id.mdd.mifare_mdd_lib.model.TopupConfirmRequest;
import id.mdd.mifare_mdd_lib.model.TopupConfirmResponse;
import id.mdd.mifare_mdd_lib.model.TopupInquiryRequest;
import id.mdd.mifare_mdd_lib.model.TopupInquiryResponse;
import id.mdd.mifare_mdd_lib.model.ValidationCardData;
import id.mdd.mifare_mdd_lib.model.ValidationRequest;
import id.mdd.mifare_mdd_lib.services.ApiUtils;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.crypto.BadPaddingException;
import javax.crypto.IllegalBlockSizeException;
import javax.crypto.NoSuchPaddingException;
import javax.crypto.spec.SecretKeySpec;
import kotlin.Metadata;
import kotlin.UInt;
import kotlin.collections.ArraysKt;
import kotlin.collections.CollectionsKt;
import kotlin.io.FilesKt;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;
import kotlin.jvm.internal.StringCompanionObject;
import kotlin.ranges.IntRange;
import kotlin.text.CharsKt;
import kotlin.text.Charsets;
import kotlin.text.Regex;
import kotlin.text.StringsKt;
import org.apache.http.HttpStatus;
import org.apache.http.cookie.ClientCookie;
import org.apache.james.mime4j.dom.field.ContentDispositionField;

@Metadata(d1 = {"\u0000ì\u0001\n\u0002\u0018\u0002\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0018\u0002\n\u0002\b\u0005\n\u0002\u0010$\n\u0002\u0010\u000e\n\u0002\b\u0005\n\u0002\u0010\u000b\n\u0000\n\u0002\u0018\u0002\n\u0002\b\u0005\n\u0002\u0018\u0002\n\u0002\b\u0005\n\u0002\u0018\u0002\n\u0002\b\u0005\n\u0002\u0018\u0002\n\u0002\b\u0005\n\u0002\u0018\u0002\n\u0000\n\u0002\u0010\u0015\n\u0002\b\n\n\u0002\u0010\u0002\n\u0002\b\f\n\u0002\u0010\b\n\u0002\b\t\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0010\u0007\n\u0002\b\u000e\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0010 \n\u0002\u0018\u0002\n\u0002\b\u0011\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0018\u0002\n\u0002\b\n\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0018\u0002\n\u0002\b\u0005\n\u0002\u0018\u0002\n\u0002\b\f\n\u0002\u0018\u0002\n\u0002\b\u0003\n\u0002\u0018\u0002\n\u0002\b\u0006\n\u0002\u0018\u0002\n\u0002\b\r\n\u0002\u0018\u0002\n\u0002\b\b\u0018\u0000 Å\u00012\u00020\u0001:\u0002Å\u0001B\u0015\u0012\u0006\u0010\u0002\u001a\u00020\u0003\u0012\u0006\u0010\u0004\u001a\u00020\u0005¢\u0006\u0002\u0010\u0006J\b\u0010;\u001a\u00020<H\u0016J\b\u0010=\u001a\u00020<H\u0016J\b\u0010>\u001a\u00020\u0015H\u0016J\b\u0010?\u001a\u00020<H\u0016J\b\u0010@\u001a\u00020<H\u0016J\b\u0010A\u001a\u00020<H\u0016J\b\u0010B\u001a\u00020\u0015H\u0016J\b\u0010C\u001a\u00020<H\u0016J$\u0010D\u001a\u00020<2\u0006\u0010(\u001a\u00020)2\u0012\u0010\r\u001a\u000e\u0012\u0004\u0012\u00020\u000f\u0012\u0004\u0012\u00020\u000f0\u000eH\u0002J\u000e\u0010E\u001a\u00020<2\u0006\u0010F\u001a\u00020\u000fJ\u0010\u0010G\u001a\u00020<2\u0006\u0010H\u001a\u00020IH\u0016J\u000e\u0010J\u001a\u00020<2\u0006\u0010F\u001a\u00020\u000fJ0\u0010K\u001a\u00020<2\u0006\u0010L\u001a\u00020\u00052\u0006\u0010M\u001a\u00020\u000f2\u0006\u0010N\u001a\u00020\u000f2\u0006\u0010O\u001a\u00020\u000f2\u0006\u0010P\u001a\u00020IH\u0016J\u0010\u0010Q\u001a\u00020<2\u0006\u0010R\u001a\u00020SH\u0016J4\u0010T\u001a\u00020<2\b\u0010U\u001a\u0004\u0018\u00010V2\u0006\u0010W\u001a\u00020\u000f2\b\u0010X\u001a\u0004\u0018\u00010Y2\u0006\u0010Z\u001a\u00020\u00152\u0006\u0010[\u001a\u00020\\H\u0016J(\u0010]\u001a\u00020<2\u0006\u0010^\u001a\u00020I2\u0006\u0010_\u001a\u00020\u00152\u0006\u0010`\u001a\u00020\u00152\u0006\u0010a\u001a\u00020\u0015H\u0016J\u0010\u0010b\u001a\u00020\u000f2\u0006\u0010c\u001a\u00020IH\u0002J\u0010\u0010d\u001a\u00020\u000f2\u0006\u0010c\u001a\u00020IH\u0002J\b\u0010e\u001a\u00020IH\u0016J \u0010f\u001a\u00020<2\u0006\u0010g\u001a\u00020I2\u0006\u0010h\u001a\u00020\u00152\u0006\u0010i\u001a\u00020\u000fH\u0016J\b\u0010j\u001a\u00020kH\u0016J\b\u0010l\u001a\u00020\u000fH\u0016J\u000e\u0010m\u001a\b\u0012\u0004\u0012\u00020o0nH\u0016J\b\u0010p\u001a\u00020<H\u0002J\u0010\u0010q\u001a\u00020<2\u0006\u0010r\u001a\u00020IH\u0016J\u0010\u0010q\u001a\u00020<2\u0006\u0010s\u001a\u00020\u000fH\u0016J,\u0010q\u001a\u00020<2\u0006\u0010s\u001a\u00020\u000f2\u0006\u0010g\u001a\u00020I2\u0012\u0010\r\u001a\u000e\u0012\u0004\u0012\u00020\u000f\u0012\u0004\u0012\u00020\u000f0\u000eH\u0016J\u0018\u0010t\u001a\u00020<2\u0006\u0010r\u001a\u00020I2\u0006\u0010P\u001a\u00020IH\u0016J\u000e\u0010u\u001a\u00020\u00152\u0006\u0010v\u001a\u00020\u000fJD\u0010w\u001a\u00020<2\u0006\u0010x\u001a\u00020\u000f2\b\u0010y\u001a\u0004\u0018\u00010\u000f2\b\u0010z\u001a\u0004\u0018\u00010\u000f2\u0006\u0010{\u001a\u00020I2\u0006\u0010^\u001a\u00020I2\u0006\u0010|\u001a\u00020I2\u0006\u0010H\u001a\u00020IH\u0016J<\u0010w\u001a\u00020<2\b\u0010y\u001a\u0004\u0018\u00010\u000f2\b\u0010z\u001a\u0004\u0018\u00010\u000f2\u0006\u0010}\u001a\u00020I2\u0006\u0010^\u001a\u00020I2\u0006\u0010|\u001a\u00020I2\u0006\u0010~\u001a\u00020IH\u0016J8\u0010\u007f\u001a\u00020<2\u0006\u0010y\u001a\u00020\u000f2\u0006\u0010z\u001a\u00020\u000f2\u0006\u0010}\u001a\u00020I2\u0006\u0010^\u001a\u00020I2\u0006\u0010|\u001a\u00020I2\u0006\u0010~\u001a\u00020IH\u0016J\u0019\u0010\u0080\u0001\u001a\t\u0012\u0004\u0012\u00020\u000f0\u0081\u00012\u0007\u0010\u0082\u0001\u001a\u00020\u000fH\u0016Jn\u0010\u0083\u0001\u001a\u0005\u0018\u00010\u0084\u00012\u0007\u0010\u0082\u0001\u001a\u00020\u000f2\u0007\u0010\u0085\u0001\u001a\u00020\u000f2\u0007\u0010\u0086\u0001\u001a\u00020\u000f2\u0007\u0010\u0087\u0001\u001a\u00020\u000f2\u0006\u0010H\u001a\u00020\u000f2\u0007\u0010\u0088\u0001\u001a\u00020\u000f2\u0007\u0010\u0089\u0001\u001a\u00020\u000f2\u0007\u0010\u008a\u0001\u001a\u00020\u000f2\u0007\u0010\u008b\u0001\u001a\u00020\u000f2\u0007\u0010\u008c\u0001\u001a\u00020\u000f2\u0007\u0010\u008d\u0001\u001a\u00020\u000fH\u0016Jn\u0010\u008e\u0001\u001a\u0005\u0018\u00010\u008f\u00012\u0007\u0010\u0082\u0001\u001a\u00020\u000f2\u0007\u0010\u0085\u0001\u001a\u00020\u000f2\u0007\u0010\u0086\u0001\u001a\u00020\u000f2\u0007\u0010\u0087\u0001\u001a\u00020\u000f2\u0006\u0010H\u001a\u00020\u000f2\u0007\u0010\u0088\u0001\u001a\u00020\u000f2\u0007\u0010\u0089\u0001\u001a\u00020\u000f2\u0007\u0010\u008a\u0001\u001a\u00020\u000f2\u0007\u0010\u008b\u0001\u001a\u00020\u000f2\u0007\u0010\u008c\u0001\u001a\u00020\u000f2\u0007\u0010\u008d\u0001\u001a\u00020\u000fH\u0016J\u0013\u0010\u0090\u0001\u001a\u00020<2\b\u0010\u0091\u0001\u001a\u00030\u0092\u0001H\u0016J\u000f\u0010\u0093\u0001\u001a\b\u0012\u0004\u0012\u00020\u000f0nH\u0016J\u0007\u0010\u0094\u0001\u001a\u00020\u000fJ\u0007\u0010\u0095\u0001\u001a\u00020\u000fJ\u0019\u0010\u0096\u0001\u001a\u00020<2\u000e\u0010\u0097\u0001\u001a\t\u0012\u0005\u0012\u00030\u0098\u00010nH\u0016J\u001b\u0010\u0099\u0001\u001a\u00020<2\u0007\u0010\u009a\u0001\u001a\u00020I2\u0007\u0010\u009b\u0001\u001a\u00020IH\u0016J\u0012\u0010\u009c\u0001\u001a\u00020<2\u0007\u0010\u009d\u0001\u001a\u00020\u0015H\u0016J\u0011\u0010\u009e\u0001\u001a\u00020<2\u0006\u0010H\u001a\u00020IH\u0016J$\u0010\u009f\u0001\u001a\u00020<2\u0007\u0010 \u0001\u001a\u00020\u000f2\u0007\u0010¡\u0001\u001a\u00020\u000f2\u0007\u0010¢\u0001\u001a\u00020\u000fH\u0016J\u0015\u0010£\u0001\u001a\u00020<2\n\u0010¤\u0001\u001a\u0005\u0018\u00010¥\u0001H\u0016J\u0019\u0010¦\u0001\u001a\t\u0012\u0004\u0012\u00020I0\u0081\u00012\u0007\u0010\u0082\u0001\u001a\u00020\u000fH\u0016J\u0019\u0010§\u0001\u001a\u00020<2\u0006\u0010x\u001a\u00020\u000f2\u0006\u0010H\u001a\u00020IH\u0016Jf\u0010¨\u0001\u001a\u0005\u0018\u00010©\u00012\u0007\u0010\u0087\u0001\u001a\u00020\u000f2\u0007\u0010\u008a\u0001\u001a\u00020\u000f2\u0007\u0010\u008b\u0001\u001a\u00020\u000f2\u0007\u0010ª\u0001\u001a\u00020\u000f2\u0007\u0010«\u0001\u001a\u00020\u000f2\u0007\u0010¬\u0001\u001a\u00020\u000f2\u0007\u0010\u00ad\u0001\u001a\u00020\u000f2\u0007\u0010\u0088\u0001\u001a\u00020\u000f2\u0007\u0010®\u0001\u001a\u00020\u000f2\u0007\u0010\u0085\u0001\u001a\u00020\u000fH\u0016Jn\u0010¯\u0001\u001a\u0005\u0018\u00010°\u00012\u0007\u0010\u0085\u0001\u001a\u00020\u000f2\u0007\u0010\u0086\u0001\u001a\u00020\u000f2\u0007\u0010\u0087\u0001\u001a\u00020\u000f2\u0006\u0010H\u001a\u00020\u000f2\u0007\u0010\u0088\u0001\u001a\u00020\u000f2\u0007\u0010\u0089\u0001\u001a\u00020\u000f2\u0007\u0010\u008c\u0001\u001a\u00020\u000f2\u0007\u0010\u008d\u0001\u001a\u00020\u000f2\u0007\u0010±\u0001\u001a\u00020\u000f2\u0007\u0010²\u0001\u001a\u00020\u000f2\u0007\u0010³\u0001\u001a\u00020\u000fH\u0016J+\u0010´\u0001\u001a\u00020<2\u000e\u0010µ\u0001\u001a\t\u0012\u0005\u0012\u00030\u0098\u00010n2\u0007\u0010¶\u0001\u001a\u00020\u000f2\u0007\u0010·\u0001\u001a\u00020\u0015H\u0016J+\u0010¸\u0001\u001a\u00020<2\u000e\u0010µ\u0001\u001a\t\u0012\u0005\u0012\u00030\u0098\u00010n2\u0007\u0010¶\u0001\u001a\u00020\u000f2\u0007\u0010·\u0001\u001a\u00020\u0015H\u0016J\u0011\u0010¹\u0001\u001a\u00020\u000f2\u0006\u0010c\u001a\u00020IH\u0002J\u001b\u0010º\u0001\u001a\u00020\u000f2\t\u0010\u0087\u0001\u001a\u0004\u0018\u00010\u000f2\u0007\u0010»\u0001\u001a\u00020\u000fJ\u0013\u0010¼\u0001\u001a\u00020\u00152\b\u0010½\u0001\u001a\u00030¾\u0001H\u0016J\u0010\u0010¿\u0001\u001a\u00020\u00152\u0007\u0010À\u0001\u001a\u00020\u000fJ\u0019\u0010Á\u0001\u001a\u00020<2\u0006\u0010x\u001a\u00020\u000f2\u0006\u0010H\u001a\u00020IH\u0016J\u0018\u0010Â\u0001\u001a\u00020<2\u0006\u0010F\u001a\u00020\u000f2\u0007\u0010Ã\u0001\u001a\u00020\u000fJ\u001b\u0010Ä\u0001\u001a\u00020<2\u0007\u0010¤\u0001\u001a\u00020\u000f2\u0007\u0010Ã\u0001\u001a\u00020\u000fH\u0016R\u0011\u0010\u0007\u001a\u00020\b¢\u0006\b\n\u0000\u001a\u0004\b\t\u0010\nR\u0011\u0010\u0002\u001a\u00020\u0003¢\u0006\b\n\u0000\u001a\u0004\b\u000b\u0010\fR&\u0010\r\u001a\u000e\u0012\u0004\u0012\u00020\u000f\u0012\u0004\u0012\u00020\u000f0\u000eX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0010\u0010\u0011\"\u0004\b\u0012\u0010\u0013R\u000e\u0010\u0014\u001a\u00020\u0015X\u0082\u000e¢\u0006\u0002\n\u0000R\u001a\u0010\u0016\u001a\u00020\u0017X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0018\u0010\u0019\"\u0004\b\u001a\u0010\u001bR\u000e\u0010\u0004\u001a\u00020\u0005X\u0082\u0004¢\u0006\u0002\n\u0000R\u001a\u0010\u001c\u001a\u00020\u001dX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001e\u0010\u001f\"\u0004\b \u0010!R\u001c\u0010\"\u001a\u0004\u0018\u00010#X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b$\u0010%\"\u0004\b&\u0010'R\u001c\u0010(\u001a\u0004\u0018\u00010)X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b*\u0010+\"\u0004\b,\u0010-R\u0010\u0010.\u001a\u0004\u0018\u00010/X\u0082\u000e¢\u0006\u0002\n\u0000R\u001a\u00100\u001a\u000201X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b2\u00103\"\u0004\b4\u00105R\u001a\u00106\u001a\u00020\u000fX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b7\u00108\"\u0004\b9\u0010:¨\u0006Æ\u0001"}, d2 = {"Lid/mdd/mifare_mdd_lib/MifareTicketing;", "Lid/mdd/mifare_mdd_lib/MifareTicketingPresenter;", "callback", "Lid/mdd/mifare_mdd_lib/MifareTicketingCallback;", "mContext", "Landroid/content/Context;", "(Lid/mdd/mifare_mdd_lib/MifareTicketingCallback;Landroid/content/Context;)V", "apiUtils", "Lid/mdd/mifare_mdd_lib/services/ApiUtils;", "getApiUtils", "()Lid/mdd/mifare_mdd_lib/services/ApiUtils;", "getCallback", "()Lid/mdd/mifare_mdd_lib/MifareTicketingCallback;", "initParameter", "", "", "getInitParameter", "()Ljava/util/Map;", "setInitParameter", "(Ljava/util/Map;)V", "isSunmi", "", "logFile", "Lid/mdd/mifare_mdd_lib/LogFile;", "getLogFile", "()Lid/mdd/mifare_mdd_lib/LogFile;", "setLogFile", "(Lid/mdd/mifare_mdd_lib/LogFile;)V", "mTicketingLibV3", "Lid/mdd/mifare_mdd_lib/MifareTicketingV3;", "getMTicketingLibV3", "()Lid/mdd/mifare_mdd_lib/MifareTicketingV3;", "setMTicketingLibV3", "(Lid/mdd/mifare_mdd_lib/MifareTicketingV3;)V", "mddLib", "Lcom/medicom/dudikov/mybanklibrary/mddMoneyLib;", "getMddLib", "()Lcom/medicom/dudikov/mybanklibrary/mddMoneyLib;", "setMddLib", "(Lcom/medicom/dudikov/mybanklibrary/mddMoneyLib;)V", "myReader", "Lcom/medicom/dudikov/mybanklibrary/readerLib;", "getMyReader", "()Lcom/medicom/dudikov/mybanklibrary/readerLib;", "setMyReader", "(Lcom/medicom/dudikov/mybanklibrary/readerLib;)V", "nativeLibrary", "Lcom/medicom/dudikov/mybanklibrary/nativeLib;", "pCardType", "", "getPCardType", "()[I", "setPCardType", "([I)V", "sn", "getSn", "()Ljava/lang/String;", "setSn", "(Ljava/lang/String;)V", "activateCard", "", "activateKey", "activateLibrary", "activationCard", "byPassActivation", "bypassActivateKey", "clearGate", "clearTag", "configurePrepaidLib", "createFile", ContentDispositionField.PARAM_FILENAME, "deductBalanceCard", "amount", "", "deleteContent", "exportLog", "context", "serialNumber", "gateName", "date", "env", "generateImagePrint", "logo", "Landroid/graphics/Bitmap;", "generateReceiptTopup", "receiptLayout", "Lcom/github/danielfelgar/drawreceiptlib/ReceiptBuilder;", "text", "bitmapLogo", "Landroid/graphics/drawable/Drawable;", "isBluetooth", "paperWidth", "", "getAllInfoTicket", ClientCookie.VERSION_ATTR, "isCheckValidation", "isCheckMin", "isCheckListHistory", "getBankMid", "bankCode", "getBankTid", "getCardType", "getDebugToken", "driver", "imeiExist", "imeiIfNotExist", "getLastResult", "Lid/mdd/mifare_mdd_lib/model/TicketingResult;", "getLibraryVersion", "getProductCode", "", "Lid/mdd/mifare_mdd_lib/model/GateName;", "initApiKey", "initEngine", "selectedEngine", "debugResponse", "initLibrary", "isNumeric", "toCheck", "postPersoCard", "cardNumberInquiry", "name", "regDb", "expirityEpoch", "deposit", "expirity", "minBalance", "postPersoCardPOS", "prepaidBlockList", "Ljava/util/ArrayList;", "mid", "prepaidDeduct", "Lid/mdd/mifare_mdd_lib/model/DeductPrepaidResponse;", "tid", "bid", "cardNumber", "reffNo", "prevBalance", "lastBalance", "samReport", "deviceTimestamp", "requestTimestamp", "prepaidRefund", "Lid/mdd/mifare_mdd_lib/model/RefundPrepaidResponse;", "pushDataDiagnostic", "diagnosticModel", "Lid/mdd/mifare_mdd_lib/model/DiagnosticModel;", "readConfig", "readHostPrepaid", "readHostStrapi", "redeemMultiTicket", "listTicket", "Lid/mdd/mifare_mdd_lib/model/Gate;", "redeemTicket", "gate", "quantity", "refundCard", "cashOutOnly", "refundDepositBalanceCard", "setBaseUrl", "hostTrend", "hostDolan", "hostPrepaid", "setTag", "tag", "Landroid/nfc/Tag;", "topupAmountList", "topupBalanceCard", "topupConfirm", "Lid/mdd/mifare_mdd_lib/model/TopupConfirmResponse;", "approvalCode", "paymentMethod", "paymentProvider", "transactionId", "paymentNotes", "topupInquiry", "Lid/mdd/mifare_mdd_lib/model/TopupInquiryResponse;", "username", "outletId", "persoReff", "topupTicket", "listGate", "uid", "isMulti", "topupTickets", "translateBankCode", "validateMifareCard", "cardUid", "validateMinExpiryCard", "ticket", "Lid/mdd/mifare_mdd_lib/model/Ticket;", "validateNonRFIDKey", "key", "voidBalanceCard", "writeFile", "inputText", "writeLogFile", "Companion", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class MifareTicketing implements MifareTicketingPresenter {
    private static final int USE_NFC_NATIVE = 0;
    private final ApiUtils apiUtils;
    private final MifareTicketingCallback callback;
    private Map<String, String> initParameter;
    private boolean isSunmi;
    private LogFile logFile;
    private final Context mContext;
    private MifareTicketingV3 mTicketingLibV3;
    private mddMoneyLib mddLib;
    private readerLib myReader;
    private nativeLib nativeLibrary;
    private int[] pCardType;
    private String sn;

    public static final Companion INSTANCE = new Companion(null);
    private static final int USE_PAX_ENGGINE = 1;
    private static final int USE_SunMiP2_ENGGINE = 8;
    private static final int USE_Dcard_D8_N = 12;

    private final String translateBankCode(int bankCode) {
        if (bankCode == 48) {
            return "MANDIRI OLD APPLET";
        }
        if (bankCode == 80) {
            return "NOBU";
        }
        if (bankCode == 255) {
            return "UNKNOWN";
        }
        if (bankCode == 304) {
            return "MANDIRI NEW APPLET";
        }
        if (bankCode == 816) {
            return "MANDIRI EMONEY";
        }
        if (bankCode == 819) {
            return "BNI TAPCASH";
        }
        if (bankCode == 560) {
            return "MANDIRI OFF-OLD";
        }
        if (bankCode == 561) {
            return "MANDIRI OFF-NEW";
        }
        switch (bankCode) {
            case 50:
                return "BRI";
            case 51:
                return "BNI";
            case 52:
                return "DKI-OLD";
            case 53:
                return "BCA";
            case 54:
                return "NOBU";
            case 55:
                return "DKI-NEW";
            default:
                return "Unknown";
        }
    }

    @Override
    public void generateImagePrint(Bitmap logo) {
        Intrinsics.checkNotNullParameter(logo, "logo");
    }

    @Override
    public String getLibraryVersion() {
        return "";
    }

    public MifareTicketing(MifareTicketingCallback mifareTicketingCallback, Context context) {
        Intrinsics.checkNotNullParameter(mifareTicketingCallback, "callback");
        Intrinsics.checkNotNullParameter(context, "mContext");
        this.callback = mifareTicketingCallback;
        this.mContext = context;
        this.mTicketingLibV3 = new MifareTicketingV3(this);
        this.initParameter = new LinkedHashMap();
        this.sn = "";
        this.pCardType = new int[1];
        this.logFile = LogFile.INSTANCE;
        this.apiUtils = new ApiUtils();
    }

    public final MifareTicketingCallback getCallback() {
        return this.callback;
    }

    @Metadata(d1 = {"\u0000\u0014\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\t\b\u0086\u0003\u0018\u00002\u00020\u0001B\u0007\b\u0002¢\u0006\u0002\u0010\u0002R\u0014\u0010\u0003\u001a\u00020\u0004X\u0086D¢\u0006\b\n\u0000\u001a\u0004\b\u0005\u0010\u0006R\u0014\u0010\u0007\u001a\u00020\u0004X\u0086D¢\u0006\b\n\u0000\u001a\u0004\b\b\u0010\u0006R\u0014\u0010\t\u001a\u00020\u0004X\u0086D¢\u0006\b\n\u0000\u001a\u0004\b\n\u0010\u0006R\u0014\u0010\u000b\u001a\u00020\u0004X\u0086D¢\u0006\b\n\u0000\u001a\u0004\b\f\u0010\u0006¨\u0006\r"}, d2 = {"Lid/mdd/mifare_mdd_lib/MifareTicketing$Companion;", "", "()V", "USE_Dcard_D8_N", "", "getUSE_Dcard_D8_N", "()I", "USE_NFC_NATIVE", "getUSE_NFC_NATIVE", "USE_PAX_ENGGINE", "getUSE_PAX_ENGGINE", "USE_SunMiP2_ENGGINE", "getUSE_SunMiP2_ENGGINE", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
    public static final class Companion {
        public Companion(DefaultConstructorMarker defaultConstructorMarker) {
            this();
        }

        private Companion() {
        }

        public final int getUSE_NFC_NATIVE() {
            return MifareTicketing.USE_NFC_NATIVE;
        }

        public final int getUSE_PAX_ENGGINE() {
            return MifareTicketing.USE_PAX_ENGGINE;
        }

        public final int getUSE_SunMiP2_ENGGINE() {
            return MifareTicketing.USE_SunMiP2_ENGGINE;
        }

        public final int getUSE_Dcard_D8_N() {
            return MifareTicketing.USE_Dcard_D8_N;
        }
    }

    public final MifareTicketingV3 getMTicketingLibV3() {
        return this.mTicketingLibV3;
    }

    public final void setMTicketingLibV3(MifareTicketingV3 mifareTicketingV3) {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "<set-?>");
        this.mTicketingLibV3 = mifareTicketingV3;
    }

    public final readerLib getMyReader() {
        return this.myReader;
    }

    public final void setMyReader(readerLib readerlib) {
        this.myReader = readerlib;
    }

    public final mddMoneyLib getMddLib() {
        return this.mddLib;
    }

    public final void setMddLib(mddMoneyLib mddmoneylib) {
        this.mddLib = mddmoneylib;
    }

    public final Map<String, String> getInitParameter() {
        return this.initParameter;
    }

    public final void setInitParameter(Map<String, String> map) {
        Intrinsics.checkNotNullParameter(map, "<set-?>");
        this.initParameter = map;
    }

    public final String getSn() {
        return this.sn;
    }

    public final void setSn(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.sn = str;
    }

    public final int[] getPCardType() {
        return this.pCardType;
    }

    public final void setPCardType(int[] iArr) {
        Intrinsics.checkNotNullParameter(iArr, "<set-?>");
        this.pCardType = iArr;
    }

    public final LogFile getLogFile() {
        return this.logFile;
    }

    public final void setLogFile(LogFile logFile) {
        Intrinsics.checkNotNullParameter(logFile, "<set-?>");
        this.logFile = logFile;
    }

    public final ApiUtils getApiUtils() {
        return this.apiUtils;
    }

    @Override
    public void initEngine(String debugResponse) {
        Intrinsics.checkNotNullParameter(debugResponse, "debugResponse");
        try {
            this.isSunmi = false;
            nativeLib nativelib = new nativeLib(this.mContext, 1);
            this.myReader = new readerLib(this.mContext, true, 1);
            nativelib.setRandom("0123456789AB0123456789AB");
            nativelib.generateDebugCert();
            readerLib readerlib = this.myReader;
            if (readerlib != null) {
                readerlib.activateDebug(this.mContext, debugResponse);
            }
            readerLib readerlib2 = this.myReader;
            if (readerlib2 != null) {
                readerlib2.enableMifareClassicBaseCard(true);
            }
            readerLib readerlib3 = this.myReader;
            if (readerlib3 != null) {
                readerlib3.readerMddTicketingLoadKey();
            }
            this.mddLib = new mddMoneyLib();
            initApiKey();
            this.callback.onSuccessInitEngine();
        } catch (Exception e) {
            e.printStackTrace();
            this.callback.onErrorOperation(Intrinsics.stringPlus("Failed Init ", e.getMessage()), "0000");
        }
    }

    @Override
    public void initEngine(String debugResponse, int driver, Map<String, String> initParameter) {
        Intrinsics.checkNotNullParameter(debugResponse, "debugResponse");
        Intrinsics.checkNotNullParameter(initParameter, "initParameter");
        try {
            this.isSunmi = false;
            readerLib readerlib = new readerLib(this.mContext, true, driver);
            this.myReader = readerlib;
            readerlib.activateDebug(this.mContext, debugResponse);
            readerLib readerlib2 = this.myReader;
            if (readerlib2 != null) {
                setInitParameter(initParameter);
                configurePrepaidLib(readerlib2, initParameter);
            }
            readerLib readerlib3 = this.myReader;
            if (readerlib3 != null) {
                readerlib3.enableMifareClassicBaseCard(true);
            }
            readerLib readerlib4 = this.myReader;
            if (readerlib4 != null) {
                readerlib4.readerMddTicketingLoadKey();
            }
            mddMoneyLib mddmoneylib = new mddMoneyLib();
            this.mddLib = mddmoneylib;
            String str = initParameter.get("mifare_mid");
            String str2 = "0000000000000000";
            if (str == null) {
                str = "0000000000000000";
            }
            String str3 = initParameter.get("mifare_tid");
            if (str3 != null) {
                str2 = str3;
            }
            mddmoneylib.mddTicketingSetConfig(str, str2);
            readerLib readerlib5 = this.myReader;
            if (readerlib5 != null) {
                String deviceSN = readerlib5.getDeviceSN();
                Intrinsics.checkNotNullExpressionValue(deviceSN, "it.deviceSN");
                setSn(deviceSN);
            }
            initApiKey();
            this.callback.onSuccessInitEngine();
        } catch (Exception e) {
            e.printStackTrace();
            this.callback.onErrorOperation(Intrinsics.stringPlus("Failed Init ", e.getMessage()), "0000");
        }
    }

    private final void configurePrepaidLib(readerLib myReader, Map<String, String> initParameter) {
        configFlash configflash;
        String str;
        String str2;
        String str3;
        String str4;
        String str5;
        String str6;
        String str7;
        String str8;
        String str9;
        String str10;
        if (myReader.readerFlashAvail()) {
            int[] iArr = new int[1];
            int[] iArr2 = new int[1];
            int[] iArr3 = new int[1];
            myReader.readerFlashInfo(iArr, iArr2, iArr3);
            int i = iArr2[0] - 1;
            myReader.readerFlashBlockInfo(i, new int[1], new int[1]);
            byte[] bArr = new byte[iArr[0]];
            myReader.readerFlashReadBlock(i, bArr);
            configflash = new configFlash(iArr[0], iArr2[0], iArr3[0], i, bArr);
            Log.d("MifareTicketingInit", configflash.getSign());
            Log.d("MifareTicketingInit", utilsLib.ByteArrayToHexString(configflash.getMandiriPin()));
            Log.d("MifareTicketingInit", utilsLib.ByteArrayToHexString(configflash.getMandiriTid()));
            Log.d("MifareTicketingInit", utilsLib.ByteArrayToHexString(configflash.getMandiriMid()));
            Log.d("MifareTicketingInit", utilsLib.ByteArrayToHexString(configflash.getMandiriMactos()));
        } else {
            configflash = null;
        }
        String str11 = "0";
        if (myReader.mandiriEnabled()) {
            byte[] bArrHexStringToByteArray = utilsLib.HexStringToByteArray(initParameter.get("mandiri_sam_pin"));
            byte[] bArrHexStringToByteArray2 = utilsLib.HexStringToByteArray(initParameter.get("mandiri_mid"));
            byte[] bArrHexStringToByteArray3 = utilsLib.HexStringToByteArray(initParameter.get("mandiri_tid"));
            myReader.mandiriDeductSetConfig(bArrHexStringToByteArray, bArrHexStringToByteArray2, bArrHexStringToByteArray3);
            if (initParameter.get("mandiri_sam_slot") != null) {
                String str12 = initParameter.get("mandiri_sam_slot");
                Intrinsics.checkNotNull(str12);
                str10 = str12;
            } else {
                str10 = "0";
            }
            myReader.readerMandiriSetSamSlot(Integer.parseInt(str10));
            myReader.readerMandiriEnableFastDeduct();
            if (configflash != null) {
                configflash.setMandiriTid(bArrHexStringToByteArray3);
                configflash.setMandiriMid(bArrHexStringToByteArray2);
                configflash.setMandiriPin(bArrHexStringToByteArray);
            }
        }
        String str13 = "1";
        if (myReader.bniEnabled()) {
            myReader.bniSetConfig(utilsLib.HexStringToByteArray(initParameter.get("bni_merried")), utilsLib.HexStringToByteArray(initParameter.get("bni_tid")));
            if (initParameter.get("bni_sam_slot") != null) {
                String str14 = initParameter.get("bni_sam_slot");
                Intrinsics.checkNotNull(str14);
                str9 = str14;
            } else {
                str9 = "1";
            }
            myReader.readerBniSetSamSlot(Integer.parseInt(str9));
        }
        if (myReader.briEnabled()) {
            byte[] bArrHexStringToByteArray4 = utilsLib.HexStringToByteArray(initParameter.get("bri_mid"));
            byte[] bArrHexStringToByteArray5 = utilsLib.HexStringToByteArray(initParameter.get("bri_tid"));
            byte[] bArrHexStringToByteArray6 = utilsLib.HexStringToByteArray(initParameter.get("bri_procode"));
            if (initParameter.get("bri_batch") != null) {
                String str15 = initParameter.get("bri_batch");
                Intrinsics.checkNotNull(str15);
                str7 = str15;
            } else {
                str7 = "1";
            }
            int i2 = Integer.parseInt(str7);
            if (initParameter.get("bri_reference") != null) {
                String str16 = initParameter.get("bri_reference");
                Intrinsics.checkNotNull(str16);
                str13 = str16;
            }
            myReader.briSetConfig(bArrHexStringToByteArray4, bArrHexStringToByteArray5, bArrHexStringToByteArray6, (byte) i2, Integer.parseInt(str13));
            if (initParameter.get("bri_sam_slot") != null) {
                String str17 = initParameter.get("bri_sam_slot");
                Intrinsics.checkNotNull(str17);
                str8 = str17;
            } else {
                str8 = "2";
            }
            myReader.readerBriSetSamSlot(Integer.parseInt(str8));
        }
        String str18 = "";
        if (myReader.bcaEnabled()) {
            if (initParameter.get("bca_mid") != null) {
                String str19 = initParameter.get("bca_mid");
                Intrinsics.checkNotNull(str19);
                str3 = str19;
            } else {
                str3 = "";
            }
            if (initParameter.get("bca_tid") != null) {
                String str20 = initParameter.get("bca_tid");
                Intrinsics.checkNotNull(str20);
                str4 = str20;
            } else {
                str4 = "";
            }
            if (initParameter.get("bca_min_balance") != null) {
                String str21 = initParameter.get("bca_min_balance");
                Intrinsics.checkNotNull(str21);
                str5 = str21;
            } else {
                str5 = "0";
            }
            int i3 = Integer.parseInt(str5);
            if (initParameter.get("bca_sam_slot") != null) {
                String str22 = initParameter.get("bca_sam_slot");
                Intrinsics.checkNotNull(str22);
                str6 = str22;
            } else {
                str6 = "3";
            }
            myReader.readerBcaSetSamSlot(Integer.parseInt(str6));
            myReader.bcaSetConfig(str3, str4, i3, new String[1]);
            Log.d("INIT_READER_BCA", myReader.bcaGetConfig());
        }
        if (myReader.dkiEnabled()) {
            if (initParameter.get("dki_mid") != null) {
                String str23 = initParameter.get("dki_mid");
                Intrinsics.checkNotNull(str23);
                str = str23;
            } else {
                str = "";
            }
            if (initParameter.get("dki_tid") != null) {
                String str24 = initParameter.get("dki_tid");
                Intrinsics.checkNotNull(str24);
                str2 = str24;
            } else {
                str2 = "";
            }
            if (initParameter.get("dki_stan_start") != null) {
                String str25 = initParameter.get("dki_stan_start");
                Intrinsics.checkNotNull(str25);
                str18 = str25;
            }
            if (initParameter.get("dki_sam_slot") != null) {
                String str26 = initParameter.get("dki_sam_slot");
                Intrinsics.checkNotNull(str26);
                str11 = str26;
            }
            myReader.readerDkiSetSamSlot(Integer.parseInt(str11));
            myReader.dkiSetDevMode(false);
            byte[] bytes = str.getBytes(Charsets.UTF_8);
            Intrinsics.checkNotNullExpressionValue(bytes, "this as java.lang.String).getBytes(charset)");
            byte[] bytes2 = str2.getBytes(Charsets.UTF_8);
            Intrinsics.checkNotNullExpressionValue(bytes2, "this as java.lang.String).getBytes(charset)");
            myReader.dkiSetConfig(bytes, bytes2, Byte.parseByte(str18));
        }
        if (myReader.readerFlashAvail()) {
            Intrinsics.checkNotNull(configflash);
            myReader.readerFlashWriteBlock(configflash.getFlashNr(), configflash.getComposesFlash());
        }
    }

    @Override
    public int getCardType() {
        if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
            this.mTicketingLibV3.getCardInfo(true, true, true, false);
            return this.mTicketingLibV3.getLastCard().getCardType();
        }
        int[] iArr = new int[1];
        int[] iArr2 = {OrganicDriver.CARDTYPE_MIFARE};
        readerLib readerlib = this.myReader;
        Intrinsics.checkNotNull(readerlib);
        if (readerlib.findCard(5000, new byte[16], new byte[1], iArr2)) {
            try {
                this.callback.onCardDetected();
                mddMoneyLib mddmoneylib = this.mddLib;
                Intrinsics.checkNotNull(mddmoneylib);
                if (mddmoneylib.mddTicketingGetCardType(iArr2, iArr)) {
                    return iArr2[0];
                }
            } catch (Exception e) {
                MifareTicketingCallback mifareTicketingCallback = this.callback;
                String strStringPlus = Intrinsics.stringPlus("Failed Redeem ", e.getMessage());
                String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                mifareTicketingCallback.onErrorOperation(strStringPlus, string);
                e.printStackTrace();
            }
        } else {
            MifareTicketingCallback mifareTicketingCallback2 = this.callback;
            String string2 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
            mifareTicketingCallback2.onErrorOperation("Failed detect card", string2);
        }
        return 0;
    }

    @Override
    public void redeemTicket(int gate, int quantity) {
        MifareTicketingV3 mifareTicketingV3 = this.mTicketingLibV3;
        mifareTicketingV3.redeemTicket(mifareTicketingV3.getLastCard(), gate, quantity);
    }

    @Override
    public void redeemMultiTicket(List<Gate> listTicket) {
        Intrinsics.checkNotNullParameter(listTicket, "listTicket");
        this.mTicketingLibV3.getLastCard().setListGate(listTicket);
        MifareTicketingV3 mifareTicketingV3 = this.mTicketingLibV3;
        mifareTicketingV3.redeemMultiTicket(mifareTicketingV3.getLastCard());
    }

    @Override
    public void refundCard(boolean cashOutOnly) {
        MifareTicketingV3 mifareTicketingV3 = this.mTicketingLibV3;
        mifareTicketingV3.refundCard(mifareTicketingV3.getLastCard(), cashOutOnly);
    }

    @Override
    public void getAllInfoTicket(int version, boolean isCheckValidation, boolean isCheckMin, boolean isCheckListHistory) {
        if (version == -1) {
            this.mTicketingLibV3.getCardInfo(true, isCheckValidation, isCheckMin, isCheckListHistory);
        } else {
            this.mTicketingLibV3.getCardInfo(false, isCheckValidation, isCheckMin, isCheckListHistory);
        }
    }

    @Override
    public void deductBalanceCard(int amount) {
        MifareTicketingV3 mifareTicketingV3 = this.mTicketingLibV3;
        mifareTicketingV3.deductBalanceCard(mifareTicketingV3.getLastCard(), amount);
    }

    @Override
    public void topupBalanceCard(String cardNumberInquiry, int amount) {
        Intrinsics.checkNotNullParameter(cardNumberInquiry, "cardNumberInquiry");
        this.mTicketingLibV3.getLastCard().setCardNumber(cardNumberInquiry);
        MifareTicketingV3 mifareTicketingV3 = this.mTicketingLibV3;
        mifareTicketingV3.topupBalanceCard(mifareTicketingV3.getLastCard(), amount);
    }

    @Override
    public void voidBalanceCard(String cardNumberInquiry, int amount) {
        Intrinsics.checkNotNullParameter(cardNumberInquiry, "cardNumberInquiry");
        this.mTicketingLibV3.getLastCard().setCardNumber(cardNumberInquiry);
        MifareTicketingV3 mifareTicketingV3 = this.mTicketingLibV3;
        mifareTicketingV3.voidBalanceCard(mifareTicketingV3.getLastCard(), amount);
    }

    @Override
    public void refundDepositBalanceCard(int amount) {
        MifareTicketingV3 mifareTicketingV3 = this.mTicketingLibV3;
        mifareTicketingV3.refundDepositBalanceCard(mifareTicketingV3.getLastCard(), amount);
    }

    @Override
    public void pushDataDiagnostic(DiagnosticModel diagnosticModel) {
        Intrinsics.checkNotNullParameter(diagnosticModel, "diagnosticModel");
        this.apiUtils.pushDataDiagnostic(diagnosticModel);
    }

    @Override
    public void postPersoCard(final String cardNumberInquiry, final String name, final String regDb, final int expirityEpoch, final int version, final int deposit, final int amount) throws Exception {
        Intrinsics.checkNotNullParameter(cardNumberInquiry, "cardNumberInquiry");
        if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
            throw new Exception("Use MifareTicketingV3");
        }
        AsyncTask.execute(new Runnable() {
            @Override
            public final void run() {
                MifareTicketing.m361postPersoCard$lambda2(this.f$0, cardNumberInquiry, name, regDb, expirityEpoch, version, deposit, amount);
            }
        });
    }

    public static final void m361postPersoCard$lambda2(MifareTicketing mifareTicketing, String str, String str2, String str3, int i, int i2, int i3, int i4) {
        int iMddTicketingGetCardType;
        Intrinsics.checkNotNullParameter(mifareTicketing, "this$0");
        Intrinsics.checkNotNullParameter(str, "$cardNumberInquiry");
        int time = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        int[] iArr2 = new int[1];
        int[] iArr3 = new int[1];
        int[] iArr4 = new int[1];
        int[] iArr5 = new int[1];
        int[] iArr6 = new int[1];
        int[] iArr7 = new int[1];
        int[] iArr8 = new int[1];
        String[] strArr = new String[1];
        String[] strArr2 = new String[1];
        String[] strArr3 = new String[1];
        ArrayList arrayList = new ArrayList();
        byte[] bArr = new byte[16];
        int[] iArr9 = {OrganicDriver.CARDTYPE_MIFARE};
        readerLib readerlib = mifareTicketing.myReader;
        Intrinsics.checkNotNull(readerlib);
        if (readerlib.findCard(5000, bArr, new byte[1], iArr9)) {
            try {
                mifareTicketing.callback.onCardDetected();
                mddMoneyLib mddmoneylib = mifareTicketing.mddLib;
                Intrinsics.checkNotNull(mddmoneylib);
                iMddTicketingGetCardType = mddmoneylib.mddTicketingGetCardType(iArr9, iArr);
                try {
                    if (iMddTicketingGetCardType != 0) {
                        Log.d("MifareTicketing", Intrinsics.stringPlus("card type ", Integer.valueOf(iArr9[0])));
                        if (iArr9[0] == 2) {
                            mddMoneyLib mddmoneylib2 = mifareTicketing.mddLib;
                            Intrinsics.checkNotNull(mddmoneylib2);
                            int[] iArr10 = iArr;
                            try {
                                mddmoneylib2.mddTicketingCardInfoJNI(strArr, iArr8, iArr2, iArr3, iArr4, iArr5, strArr2, iArr6, iArr7, iArr10);
                                if (Intrinsics.areEqual(str, strArr[0]) || str.equals("")) {
                                    mddMoneyLib mddmoneylib3 = mifareTicketing.mddLib;
                                    Intrinsics.checkNotNull(mddmoneylib3);
                                    if (mddmoneylib3.mddTicketingSetPerso(str2, utilsLib.HexStringToByteArray(str3), time, i, i2, i3, 0, iArr10)) {
                                        mddMoneyLib mddmoneylib4 = mifareTicketing.mddLib;
                                        Intrinsics.checkNotNull(mddmoneylib4);
                                        iArr = iArr10;
                                        mddmoneylib4.mddTicketingSetCardType(3, iArr);
                                        mddMoneyLib mddmoneylib5 = mifareTicketing.mddLib;
                                        Intrinsics.checkNotNull(mddmoneylib5);
                                        if (mddmoneylib5.mddTicketingBalanceTopupJNI(time, i4, iArr8, strArr3, iArr)) {
                                            mddMoneyLib mddmoneylib6 = mifareTicketing.mddLib;
                                            Intrinsics.checkNotNull(mddmoneylib6);
                                            iArr10 = iArr;
                                            mddmoneylib6.mddTicketingCardInfoJNI(strArr, iArr8, iArr2, iArr3, iArr4, iArr5, strArr2, iArr6, iArr7, iArr10);
                                            int iM491constructorimpl = UInt.m491constructorimpl(iArr4[0]);
                                            int iM491constructorimpl2 = UInt.m491constructorimpl(iArr5[0]);
                                            String strByteArrayToHexString = utilsLib.ByteArrayToHexString(bArr);
                                            Intrinsics.checkNotNullExpressionValue(strByteArrayToHexString, "ByteArrayToHexString(uid)");
                                            String str4 = strArr2[0];
                                            Intrinsics.checkNotNull(str4);
                                            Ticket ticket = new Ticket(strByteArrayToHexString, str4, MifareTicketing$$ExternalSyntheticBackport0.m(iM491constructorimpl, 10), MifareTicketing$$ExternalSyntheticBackport0.m(iM491constructorimpl2, 10), iArr6[0], iArr7[0], arrayList, null, 0, null, 0, 0, 0, 0, null, 0, 0, null, null, null, null, false, null, null, null, null, false, 0L, 268435328, null);
                                            ticket.setReport(String.valueOf(strArr3[0]));
                                            ticket.setPoint(iArr2[0]);
                                            ticket.setBalance(iArr8[0]);
                                            ticket.setCardNumber(String.valueOf(strArr[0]));
                                            iMddTicketingGetCardType = 16;
                                            if (str3 != null) {
                                                try {
                                                    ticket.setRegDb(str3);
                                                } catch (Exception e) {
                                                    e = e;
                                                    iArr9 = iArr10;
                                                }
                                            }
                                            ticket.setCardType(iArr9[0]);
                                            long[] jArr = new long[1];
                                            long[] jArr2 = new long[1];
                                            mddMoneyLib mddmoneylib7 = mifareTicketing.mddLib;
                                            Intrinsics.checkNotNull(mddmoneylib7);
                                            boolean zMddTicketingAppCounterGetInc = mddmoneylib7.mddTicketingAppCounterGetInc(true, jArr2, iArr10);
                                            mddMoneyLib mddmoneylib8 = mifareTicketing.mddLib;
                                            Intrinsics.checkNotNull(mddmoneylib8);
                                            boolean zMddTicketingAppCounterTrxInc = mddmoneylib8.mddTicketingAppCounterTrxInc(true, jArr, iArr10);
                                            System.out.println((Object) ("isSuccessAppCounter " + zMddTicketingAppCounterGetInc + ", " + jArr2[0]));
                                            System.out.println((Object) ("isSuccessTrxCounter " + zMddTicketingAppCounterTrxInc + ", " + jArr[0]));
                                            readerLib readerlib2 = mifareTicketing.myReader;
                                            if (readerlib2 != null) {
                                                readerlib2.beep();
                                            }
                                            mifareTicketing.callback.onSuccessPostPerso(ticket);
                                        }
                                    }
                                } else {
                                    mifareTicketing.callback.onErrorOperation("Invalid card", "0005");
                                }
                                return;
                            } catch (Exception e2) {
                                e = e2;
                                iArr9 = iArr10;
                                iMddTicketingGetCardType = 16;
                            }
                        } else {
                            MifareTicketingCallback mifareTicketingCallback = mifareTicketing.callback;
                            String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                            mifareTicketingCallback.onErrorOperation("Wrong card type", string);
                            return;
                        }
                    } else {
                        MifareTicketingCallback mifareTicketingCallback2 = mifareTicketing.callback;
                        String string2 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                        Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                        mifareTicketingCallback2.onErrorOperation("Failed get card type", string2);
                        return;
                    }
                } catch (Exception e3) {
                    e = e3;
                }
            } catch (Exception e4) {
                e = e4;
                iArr9 = iArr;
            }
            iMddTicketingGetCardType = 16;
            MifareTicketingCallback mifareTicketingCallback3 = mifareTicketing.callback;
            String strStringPlus = Intrinsics.stringPlus("Failed Topup ", e.getMessage());
            String string3 = Integer.toString(iArr9[0], CharsKt.checkRadix(iMddTicketingGetCardType));
            Intrinsics.checkNotNullExpressionValue(string3, "toString(this, checkRadix(radix))");
            mifareTicketingCallback3.onErrorOperation(strStringPlus, string3);
            e.printStackTrace();
            return;
        }
        MifareTicketingCallback mifareTicketingCallback4 = mifareTicketing.callback;
        String string4 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
        Intrinsics.checkNotNullExpressionValue(string4, "toString(this, checkRadix(radix))");
        mifareTicketingCallback4.onErrorOperation("Failed detect card", string4);
    }

    @Override
    public void postPersoCard(String name, String regDb, int expirity, int version, int deposit, int minBalance) throws Exception {
        if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
            throw new Exception("Use MifareTicketingV3");
        }
        this.logFile.d("MifareTicketing", "postPersoCard called");
        Date time = new GregorianCalendar(2023, 4, 8).getTime();
        long j = 1000;
        int time2 = (int) (new Date().getTime() / j);
        int time3 = (int) (time.getTime() / j);
        int[] iArr = new int[1];
        int[] iArr2 = new int[1];
        int[] iArr3 = new int[1];
        int[] iArr4 = new int[1];
        int[] iArr5 = new int[1];
        int[] iArr6 = new int[1];
        int[] iArr7 = new int[1];
        String[] strArr = new String[1];
        String[] strArr2 = new String[1];
        ArrayList arrayList = new ArrayList();
        int[] iArr8 = new int[1];
        try {
            this.logFile.d("MifareTicketing", "findCard called");
            byte[] bArr = new byte[16];
            int[] iArr9 = {OrganicDriver.CARDTYPE_MIFARE};
            readerLib readerlib = this.myReader;
            Intrinsics.checkNotNull(readerlib);
            if (readerlib.findCard(5000, bArr, new byte[1], iArr9)) {
                this.callback.onCardDetected();
                this.pCardType = new int[1];
                mddMoneyLib mddmoneylib = this.mddLib;
                Intrinsics.checkNotNull(mddmoneylib);
                if (mddmoneylib.mddTicketingGetCardType(this.pCardType, iArr8)) {
                    this.logFile.d("MifareTicketing", Intrinsics.stringPlus("card type ", Integer.valueOf(this.pCardType[0])));
                    int i = this.pCardType[0];
                    if (i == 2) {
                        mddMoneyLib mddmoneylib2 = this.mddLib;
                        Intrinsics.checkNotNull(mddmoneylib2);
                        if (mddmoneylib2.mddTicketingCardInfoJNI(strArr, iArr, iArr2, iArr3, iArr4, iArr5, strArr2, iArr6, iArr7, iArr8)) {
                            String str = strArr[0];
                            String strByteArrayToHexString = utilsLib.ByteArrayToHexString(bArr);
                            Intrinsics.checkNotNullExpressionValue(strByteArrayToHexString, "ByteArrayToHexString(uid)");
                            String strSubstring = strByteArrayToHexString.substring(0, 8);
                            Intrinsics.checkNotNullExpressionValue(strSubstring, "this as java.lang.String…ing(startIndex, endIndex)");
                            List listSplit$default = StringsKt.split$default((CharSequence) validateMifareCard(str, strSubstring), new String[]{","}, false, 0, 6, (Object) null);
                            String str2 = (String) listSplit$default.get(0);
                            if (StringsKt.equals(str2, "isValid", true) && listSplit$default.size() > 2) {
                                int i2 = deposit != 0 ? deposit : Integer.parseInt((String) listSplit$default.get(1));
                                int i3 = Integer.parseInt((String) listSplit$default.get(2));
                                this.logFile.d("PostPerso", "cardExpirity expirity(" + time3 + ") + cardExpDelta(" + i3 + ") = cardExp(" + (time2 + i3) + ')');
                                this.logFile.d("PostPerso", "Valid Card");
                                mddMoneyLib mddmoneylib3 = this.mddLib;
                                Intrinsics.checkNotNull(mddmoneylib3);
                                if (mddmoneylib3.mddTicketingSetPerso(name, utilsLib.HexStringToByteArray(regDb), time2, i3, version, i2, minBalance, iArr8)) {
                                    this.logFile.d("Result", Intrinsics.stringPlus("Report before set gate : ", Integer.valueOf(iArr8[0])));
                                    mddMoneyLib mddmoneylib4 = this.mddLib;
                                    Intrinsics.checkNotNull(mddmoneylib4);
                                    mddmoneylib4.mddTicketingSetCardType(3, iArr8);
                                    int iM491constructorimpl = UInt.m491constructorimpl(iArr4[0]);
                                    int iM491constructorimpl2 = UInt.m491constructorimpl(iArr5[0]);
                                    String strByteArrayToHexString2 = utilsLib.ByteArrayToHexString(bArr);
                                    Intrinsics.checkNotNullExpressionValue(strByteArrayToHexString2, "ByteArrayToHexString(uid)");
                                    String str3 = strArr2[0];
                                    Intrinsics.checkNotNull(str3);
                                    Ticket ticket = new Ticket(strByteArrayToHexString2, str3, MifareTicketing$$ExternalSyntheticBackport0.m(iM491constructorimpl, 10), MifareTicketing$$ExternalSyntheticBackport0.m(iM491constructorimpl2, 10), iArr6[0], iArr7[0], arrayList, null, 0, null, 0, 0, 0, 0, null, 0, 0, null, null, null, null, false, null, null, null, null, false, 0L, 268435328, null);
                                    ticket.setPoint(iArr2[0]);
                                    ticket.setBalance(iArr[0]);
                                    ticket.setCardNumber(String.valueOf(strArr[0]));
                                    if (regDb != null) {
                                        ticket.setRegDb(regDb);
                                    }
                                    ticket.setCardType(iArr9[0]);
                                    readerLib readerlib2 = this.myReader;
                                    if (readerlib2 != null) {
                                        readerlib2.beep();
                                    }
                                    this.callback.onSuccessPostPerso(ticket);
                                    return;
                                }
                                this.logFile.e("Error", Intrinsics.stringPlus("error: Failed Post Perso ", Integer.valueOf(iArr8[0])));
                                MifareTicketingCallback mifareTicketingCallback = this.callback;
                                String string = Integer.toString(iArr8[0], CharsKt.checkRadix(16));
                                Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                                mifareTicketingCallback.onErrorOperation("Failed Post Perso", string);
                                return;
                            }
                            MifareTicketingCallback mifareTicketingCallback2 = this.callback;
                            String str4 = "Invalid card " + str2 + ' ' + ((Object) strArr[0]);
                            String string2 = Integer.toString(iArr8[0], CharsKt.checkRadix(16));
                            Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                            mifareTicketingCallback2.onErrorOperation(str4, string2);
                            return;
                        }
                        MifareTicketingCallback mifareTicketingCallback3 = this.callback;
                        String string3 = Integer.toString(iArr8[0], CharsKt.checkRadix(16));
                        Intrinsics.checkNotNullExpressionValue(string3, "toString(this, checkRadix(radix))");
                        mifareTicketingCallback3.onErrorOperation("Failed get card info", string3);
                        return;
                    }
                    this.callback.onErrorOperation(Intrinsics.stringPlus("Wrong card type ", Integer.valueOf(i)), "5002");
                    return;
                }
                MifareTicketingCallback mifareTicketingCallback4 = this.callback;
                String string4 = Integer.toString(iArr8[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string4, "toString(this, checkRadix(radix))");
                mifareTicketingCallback4.onErrorOperation("Failed get card type", string4);
                return;
            }
            MifareTicketingCallback mifareTicketingCallback5 = this.callback;
            String string5 = Integer.toString(iArr8[0], CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string5, "toString(this, checkRadix(radix))");
            mifareTicketingCallback5.onErrorOperation("Failed detect card", string5);
        } catch (Exception e) {
            e.printStackTrace();
            this.callback.onErrorOperation(Intrinsics.stringPlus("Failed Post Perso ", e.getMessage()), "0099");
        }
    }

    public final boolean validateNonRFIDKey(String key) {
        Intrinsics.checkNotNullParameter(key, "key");
        int[] iArr = new int[1];
        mddMoneyLib mddmoneylib = this.mddLib;
        Intrinsics.checkNotNull(mddmoneylib);
        if (mddmoneylib.mddTicketingValidateKeyJNI(key)) {
            initApiKey();
            return true;
        }
        MifareTicketingCallback mifareTicketingCallback = this.callback;
        String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
        Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
        mifareTicketingCallback.onErrorOperation("Failed activate key", string);
        return false;
    }

    @Override
    public void activateKey() {
        AsyncTask.execute(new Runnable() {
            @Override
            public final void run() {
                MifareTicketing.m359activateKey$lambda3(this.f$0);
            }
        });
    }

    public static final void m359activateKey$lambda3(MifareTicketing mifareTicketing) {
        Intrinsics.checkNotNullParameter(mifareTicketing, "this$0");
        String[] strArr = new String[1];
        int[] iArr = new int[1];
        int[] iArr2 = {OrganicDriver.CARDTYPE_MIFARE};
        readerLib readerlib = mifareTicketing.myReader;
        Intrinsics.checkNotNull(readerlib);
        if (readerlib.findCard(5000, new byte[16], new byte[1], iArr2)) {
            try {
                mddMoneyLib mddmoneylib = mifareTicketing.mddLib;
                Intrinsics.checkNotNull(mddmoneylib);
                if (mddmoneylib.mddTicketingActivate(strArr, iArr)) {
                    mddMoneyLib mddmoneylib2 = mifareTicketing.mddLib;
                    Intrinsics.checkNotNull(mddmoneylib2);
                    if (mddmoneylib2.mddTicketingValidateKeyJNI(strArr[0])) {
                        mifareTicketing.initApiKey();
                        readerLib readerlib2 = mifareTicketing.myReader;
                        if (readerlib2 != null) {
                            readerlib2.beep();
                        }
                        mifareTicketing.callback.onSuccessActivateKey();
                        return;
                    }
                    MifareTicketingCallback mifareTicketingCallback = mifareTicketing.callback;
                    String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                    mifareTicketingCallback.onErrorOperation("Failed activate key", string);
                    return;
                }
                MifareTicketingCallback mifareTicketingCallback2 = mifareTicketing.callback;
                String string2 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                mifareTicketingCallback2.onErrorOperation("Failed get key", string2);
                return;
            } catch (Exception e) {
                MifareTicketingCallback mifareTicketingCallback3 = mifareTicketing.callback;
                String strStringPlus = Intrinsics.stringPlus("Failed activate key ", e.getMessage());
                String string3 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string3, "toString(this, checkRadix(radix))");
                mifareTicketingCallback3.onErrorOperation(strStringPlus, string3);
                e.printStackTrace();
                return;
            }
        }
        MifareTicketingCallback mifareTicketingCallback4 = mifareTicketing.callback;
        String string4 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
        Intrinsics.checkNotNullExpressionValue(string4, "toString(this, checkRadix(radix))");
        mifareTicketingCallback4.onErrorOperation("Failed detect card", string4);
    }

    private final void initApiKey() {
        byte[] mKey;
        readerLib readerlib = this.myReader;
        if (readerlib == null || (mKey = readerlib.getMKey()) == null) {
            return;
        }
        ApiUtils.Companion companion = ApiUtils.INSTANCE;
        String strByteArrayToHexString = utilsLib.ByteArrayToHexString(ArraysKt.sliceArray(mKey, new IntRange(0, 15)));
        Intrinsics.checkNotNullExpressionValue(strByteArrayToHexString, "ByteArrayToHexString(keys.sliceArray(0..15))");
        byte[] bytes = strByteArrayToHexString.getBytes(Charsets.UTF_8);
        Intrinsics.checkNotNullExpressionValue(bytes, "this as java.lang.String).getBytes(charset)");
        companion.setMk(new SecretKeySpec(bytes, "AES"));
        ApiUtils.Companion companion2 = ApiUtils.INSTANCE;
        String strByteArrayToHexString2 = utilsLib.ByteArrayToHexString(ArraysKt.sliceArray(mKey, new IntRange(16, 31)));
        Intrinsics.checkNotNullExpressionValue(strByteArrayToHexString2, "ByteArrayToHexString(keys.sliceArray(16..31))");
        byte[] bytes2 = strByteArrayToHexString2.getBytes(Charsets.UTF_8);
        Intrinsics.checkNotNullExpressionValue(bytes2, "this as java.lang.String).getBytes(charset)");
        companion2.setMc(new SecretKeySpec(bytes2, "AES"));
        ApiUtils.Companion companion3 = ApiUtils.INSTANCE;
        String strByteArrayToHexString3 = utilsLib.ByteArrayToHexString(ArraysKt.sliceArray(mKey, new IntRange(32, 47)));
        Intrinsics.checkNotNullExpressionValue(strByteArrayToHexString3, "ByteArrayToHexString(keys.sliceArray(32..47))");
        byte[] bytes3 = strByteArrayToHexString3.getBytes(Charsets.UTF_8);
        Intrinsics.checkNotNullExpressionValue(bytes3, "this as java.lang.String).getBytes(charset)");
        companion3.setWk(new SecretKeySpec(bytes3, "AES"));
        getApiUtils().initDeriveKey();
    }

    @Override
    public void activateCard() {
        AsyncTask.execute(new Runnable() {
            @Override
            public final void run() {
                MifareTicketing.m358activateCard$lambda5(this.f$0);
            }
        });
    }

    public static final void m358activateCard$lambda5(MifareTicketing mifareTicketing) {
        Intrinsics.checkNotNullParameter(mifareTicketing, "this$0");
        String[] strArr = new String[1];
        int[] iArr = new int[1];
        int[] iArr2 = {OrganicDriver.CARDTYPE_MIFARE};
        readerLib readerlib = mifareTicketing.myReader;
        Intrinsics.checkNotNull(readerlib);
        if (readerlib.findCard(5000, new byte[16], new byte[1], iArr2)) {
            try {
                mddMoneyLib mddmoneylib = mifareTicketing.mddLib;
                Intrinsics.checkNotNull(mddmoneylib);
                if (mddmoneylib.mddTicketingSetCardType(2, iArr)) {
                    readerLib readerlib2 = mifareTicketing.myReader;
                    if (readerlib2 != null) {
                        readerlib2.beep();
                    }
                    mifareTicketing.callback.onSuccessActivateKey();
                    return;
                }
                MifareTicketingCallback mifareTicketingCallback = mifareTicketing.callback;
                String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                mifareTicketingCallback.onErrorOperation("Failed activation card", string);
                return;
            } catch (Exception e) {
                MifareTicketingCallback mifareTicketingCallback2 = mifareTicketing.callback;
                String strStringPlus = Intrinsics.stringPlus("Failed activate key ", e.getMessage());
                String string2 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                mifareTicketingCallback2.onErrorOperation(strStringPlus, string2);
                e.printStackTrace();
                return;
            }
        }
        MifareTicketingCallback mifareTicketingCallback3 = mifareTicketing.callback;
        String string3 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
        Intrinsics.checkNotNullExpressionValue(string3, "toString(this, checkRadix(radix))");
        mifareTicketingCallback3.onErrorOperation("Failed detect card", string3);
    }

    @Override
    public void bypassActivateKey() {
        mddMoneyLib mddmoneylib = this.mddLib;
        Intrinsics.checkNotNull(mddmoneylib);
        mddmoneylib.mddTicketingActiveLibrary();
    }

    @Override
    public void getDebugToken(int driver, boolean imeiExist, String imeiIfNotExist) throws BadPaddingException, NoSuchPaddingException, IllegalBlockSizeException, NoSuchAlgorithmException, InvalidKeyException, InvalidAlgorithmParameterException {
        Intrinsics.checkNotNullParameter(imeiIfNotExist, "imeiIfNotExist");
        nativeLib nativelib = new nativeLib(this.mContext, driver);
        if (!imeiExist) {
            nativelib.setRandom(imeiIfNotExist);
        }
        this.callback.onSuccessGetDebugToken(nativelib.generateDebugCert());
    }

    @Override
    public void initLibrary(int selectedEngine, int env) {
        String string;
        this.logFile.d("MifareTicketing", "initLibrary called");
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                string = Build.getSerial();
            } catch (SecurityException unused) {
                string = Settings.Secure.getString(this.mContext.getContentResolver(), "android_id");
                nativeLib nativelib = this.nativeLibrary;
                if (nativelib != null) {
                    nativelib.setRandom(string);
                }
            }
            Intrinsics.checkNotNullExpressionValue(string, "{\n            try {\n    …\n            }\n\n        }");
        } else {
            string = Build.SERIAL;
            Intrinsics.checkNotNullExpressionValue(string, "{\n            Build.SERIAL;\n        }");
        }
        this.logFile.d("MifareTicketing", string);
        nativeLib nativelib2 = new nativeLib(this.mContext, selectedEngine);
        this.nativeLibrary = nativelib2;
        nativelib2.setRandom(string);
        nativeLib nativelib3 = this.nativeLibrary;
        String strGenerateDebugCert = nativelib3 == null ? null : nativelib3.generateDebugCert();
        LogFile logFile = this.logFile;
        Intrinsics.checkNotNull(strGenerateDebugCert);
        logFile.d("debug_token", strGenerateDebugCert);
        try {
            String strDebugRequest = this.apiUtils.debugRequest(new KeyRequest(strGenerateDebugCert));
            if (!Intrinsics.areEqual(strDebugRequest, "")) {
                deleteContent("debug_response");
                createFile("debug_response");
                writeFile("debug_response", strDebugRequest);
            } else {
                this.logFile.d("debugresponse", strDebugRequest);
            }
            initEngine(selectedEngine);
        } catch (Exception e) {
            this.logFile.e("MifareTicketing", Intrinsics.stringPlus("<-- ", e.getLocalizedMessage()));
            this.callback.onErrorOperation(Intrinsics.stringPlus("Failed Init API ERROR: ", e.getMessage()), "0003");
        }
    }

    @Override
    public void initEngine(int selectedEngine) {
        this.logFile.d("MifareTicketing", "initEngine called");
        File file = new File(Environment.getExternalStorageDirectory() + "/Download/debug_response.txt");
        if (file.exists() && !file.isDirectory()) {
            try {
                char[] charArray = FilesKt.readText$default(file, null, 1, null).toCharArray();
                Intrinsics.checkNotNullExpressionValue(charArray, "this as java.lang.String).toCharArray()");
                ArrayList arrayList = new ArrayList();
                for (char c : charArray) {
                    if (Character.isLetterOrDigit(c)) {
                        arrayList.add(Character.valueOf(c));
                    }
                }
                String strJoinToString$default = CollectionsKt.joinToString$default(arrayList, "", null, null, 0, null, null, 62, null);
                this.nativeLibrary = new nativeLib(this.mContext, selectedEngine);
                this.logFile.d("debug_response", strJoinToString$default);
                readerLib readerlib = new readerLib(this.mContext, true, selectedEngine);
                this.myReader = readerlib;
                readerlib.activateDebug(this.mContext, strJoinToString$default);
                readerLib readerlib2 = this.myReader;
                if (readerlib2 != null) {
                    readerlib2.enableMifareClassicBaseCard(true);
                }
                readerLib readerlib3 = this.myReader;
                if (readerlib3 != null) {
                    readerlib3.readerMddTicketingLoadKey();
                }
                this.mddLib = new mddMoneyLib();
                initApiKey();
                this.callback.onSuccessInitEngine();
                return;
            } catch (Exception e) {
                e.printStackTrace();
                this.callback.onErrorOperation(Intrinsics.stringPlus("Failed Init ", e.getMessage()), "0002");
                return;
            }
        }
        this.callback.onErrorOperation("Failed Init, debug response not found", "0001");
    }

    @Override
    public boolean activateLibrary() {
        this.logFile.d("MifareTicketing", "activateLibrary called");
        boolean z = true;
        String[] strArr = new String[1];
        int[] iArr = new int[1];
        int i = OrganicDriver.CARDTYPE_MIFARE;
        try {
            int[] iArr2 = {OrganicDriver.CARDTYPE_MIFARE};
            readerLib readerlib = this.myReader;
            Intrinsics.checkNotNull(readerlib);
            if (readerlib.findCard(5000, new byte[16], new byte[1], iArr2)) {
                mddMoneyLib mddmoneylib = this.mddLib;
                Intrinsics.checkNotNull(mddmoneylib);
                if (mddmoneylib.mddTicketingActivate(strArr, iArr)) {
                    mddMoneyLib mddmoneylib2 = this.mddLib;
                    Intrinsics.checkNotNull(mddmoneylib2);
                    if (mddmoneylib2.mddTicketingValidateKeyJNI(strArr[0])) {
                        initApiKey();
                        try {
                            this.logFile.d("isValid Key", "true");
                            return true;
                        } catch (Exception e) {
                            e = e;
                            e.printStackTrace();
                            return z;
                        }
                    }
                    this.logFile.d("isValid Key", "false");
                } else {
                    LogFile logFile = this.logFile;
                    StringCompanionObject stringCompanionObject = StringCompanionObject.INSTANCE;
                    String str = String.format(Locale.getDefault(), "FAILED %04X", Arrays.copyOf(new Object[]{Integer.valueOf(iArr[0])}, 1));
                    Intrinsics.checkNotNullExpressionValue(str, "format(locale, format, *args)");
                    logFile.e("MifareTicketing", Intrinsics.stringPlus("error ", str));
                }
            } else {
                MifareTicketingCallback mifareTicketingCallback = this.callback;
                String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                mifareTicketingCallback.onErrorOperation("Failed detect card", string);
            }
            return false;
        } catch (Exception e2) {
            e = e2;
            z = false;
        }
    }

    @Override
    public void topupTicket(List<Gate> listGate, String uid, boolean isMulti) {
        Intrinsics.checkNotNullParameter(listGate, "listGate");
        Intrinsics.checkNotNullParameter(uid, "uid");
        this.mTicketingLibV3.getLastCard().setListGate(listGate);
        this.mTicketingLibV3.getLastCard().setCardUid(uid);
        MifareTicketingV3 mifareTicketingV3 = this.mTicketingLibV3;
        mifareTicketingV3.topupTicket(mifareTicketingV3.getLastCard(), isMulti);
    }

    @Override
    public void topupTickets(List<Gate> listGate, String uid, boolean isMulti) {
        Intrinsics.checkNotNullParameter(listGate, "listGate");
        Intrinsics.checkNotNullParameter(uid, "uid");
        this.mTicketingLibV3.getLastCard().setListGate(listGate);
        this.mTicketingLibV3.getLastCard().setCardUid(uid);
        MifareTicketingV3 mifareTicketingV3 = this.mTicketingLibV3;
        mifareTicketingV3.topupTicket(mifareTicketingV3.getLastCard(), isMulti);
    }

    @Override
    public void activationCard() {
        this.logFile.d("MifareTicketing", "activateCard called");
        AsyncTask.execute(new Runnable() {
            @Override
            public final void run() {
                MifareTicketing.m360activationCard$lambda7(this.f$0);
            }
        });
    }

    public static final void m360activationCard$lambda7(MifareTicketing mifareTicketing) {
        Intrinsics.checkNotNullParameter(mifareTicketing, "this$0");
        int[] iArr = new int[1];
        try {
            mifareTicketing.logFile.d("MifareTicketing", "findCard called");
            int[] iArr2 = {OrganicDriver.CARDTYPE_MIFARE};
            readerLib readerlib = mifareTicketing.myReader;
            Intrinsics.checkNotNull(readerlib);
            if (readerlib.findCard(5000, new byte[16], new byte[1], iArr2)) {
                mifareTicketing.callback.onCardDetected();
                mifareTicketing.pCardType = new int[1];
                mddMoneyLib mddmoneylib = mifareTicketing.mddLib;
                Intrinsics.checkNotNull(mddmoneylib);
                if (mddmoneylib.mddTicketingGetCardType(mifareTicketing.pCardType, iArr)) {
                    mifareTicketing.logFile.d("MifareTicketing", Intrinsics.stringPlus("card type ", Integer.valueOf(mifareTicketing.pCardType[0])));
                    int i = mifareTicketing.pCardType[0];
                    if (i == 5 || i == 1) {
                        mddMoneyLib mddmoneylib2 = mifareTicketing.mddLib;
                        Intrinsics.checkNotNull(mddmoneylib2);
                        if (mddmoneylib2.mddTicketingSetCardType(2, iArr)) {
                            mifareTicketing.callback.onSuccessActivationCard();
                            readerLib readerlib2 = mifareTicketing.myReader;
                            Intrinsics.checkNotNull(readerlib2);
                            readerlib2.beep();
                        } else {
                            MifareTicketingCallback mifareTicketingCallback = mifareTicketing.callback;
                            String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                            mifareTicketingCallback.onErrorOperation("Failed activation", string);
                        }
                    } else {
                        mifareTicketing.callback.onErrorOperation(Intrinsics.stringPlus("Wrong card type ", Integer.valueOf(i)), "5002");
                    }
                } else {
                    MifareTicketingCallback mifareTicketingCallback2 = mifareTicketing.callback;
                    String string2 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                    mifareTicketingCallback2.onErrorOperation("Failed get card type", string2);
                }
            } else {
                MifareTicketingCallback mifareTicketingCallback3 = mifareTicketing.callback;
                String string3 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string3, "toString(this, checkRadix(radix))");
                mifareTicketingCallback3.onErrorOperation("Failed detect card", string3);
            }
        } catch (Exception e) {
            e.printStackTrace();
            mifareTicketing.callback.onErrorOperation(Intrinsics.stringPlus("Failed activation ", e.getMessage()), "0099");
        }
    }

    @Override
    public void setTag(Tag tag) {
        this.logFile.d("MifareTicketing", "setTag called");
        readerLib readerlib = this.myReader;
        if (readerlib != null) {
            readerlib.lockCard(tag);
        }
        this.pCardType[0] = OrganicDriver.CARDTYPE_MIFARE;
    }

    @Override
    public void clearTag() {
        this.logFile.d("MifareTicketing", "clearTag called");
        readerLib readerlib = this.myReader;
        Intrinsics.checkNotNull(readerlib);
        readerlib.unlockCard();
    }

    @Override
    public boolean clearGate() throws Exception {
        int[] iArr = new int[1];
        if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
            throw new Exception("Enable ServerBinding don't have clearGate Function");
        }
        System.out.println((Object) "do clear gate");
        this.logFile.d("MifareTicketing", "findCard called");
        int[] iArr2 = {OrganicDriver.CARDTYPE_MIFARE};
        readerLib readerlib = this.myReader;
        Intrinsics.checkNotNull(readerlib);
        if (readerlib.findCard(5000, new byte[16], new byte[1], iArr2)) {
            mddMoneyLib mddmoneylib = this.mddLib;
            Intrinsics.checkNotNull(mddmoneylib);
            if (mddmoneylib.mddTicketingGetClear(iArr)) {
                System.out.println((Object) "Success clear gate");
                return true;
            }
        }
        return false;
    }

    @Override
    public List<String> readConfig() {
        this.logFile.d("MifareTicketing", "readConfig called");
        List<String> listListOf = CollectionsKt.listOf("");
        File file = new File(Environment.getExternalStorageDirectory() + "/Download/base_url.txt");
        if (file.exists() && !file.isDirectory()) {
            try {
                return FilesKt.readLines$default(file, null, 1, null);
            } catch (IOException e) {
                e.printStackTrace();
                return listListOf;
            }
        }
        this.callback.onErrorOperation("Failed get config, file not found", "0001");
        return listListOf;
    }

    @Override
    public List<GateName> getProductCode() {
        this.logFile.d("MifareTicketing", "getProductCode called");
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder().permitAll().build());
        return this.apiUtils.productCodeRequest();
    }

    @Override
    public void byPassActivation() {
        this.logFile.d("MifareTicketing", "byPassActivation called");
        mddMoneyLib mddmoneylib = this.mddLib;
        Intrinsics.checkNotNull(mddmoneylib);
        mddmoneylib.mddTicketingActiveLibrary();
    }

    @Override
    public ArrayList<Integer> topupAmountList(String mid) {
        Intrinsics.checkNotNullParameter(mid, "mid");
        this.logFile.d("MifareTicketing", "topupAmountList called");
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder().permitAll().build());
        ArrayList<Integer> arrayList = new ArrayList<>();
        try {
            return this.apiUtils.topupAmountListRequest(new TopupAmountListRequest(mid));
        } catch (Exception e) {
            this.logFile.e("MifareTicketing", Intrinsics.stringPlus("<-- ", e.getLocalizedMessage()));
            return arrayList;
        }
    }

    @Override
    public ArrayList<String> prepaidBlockList(String mid) {
        Intrinsics.checkNotNullParameter(mid, "mid");
        this.logFile.d("MifareTicketing", "prepaidBlockList called");
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder().permitAll().build());
        ArrayList<String> arrayList = new ArrayList<>();
        try {
            return this.apiUtils.prepaidBlockListRequest(new PrepaidBlockListRequest(mid));
        } catch (Exception e) {
            this.logFile.e("MifareTicketing", Intrinsics.stringPlus("<-- ", e.getLocalizedMessage()));
            return arrayList;
        }
    }

    @Override
    public TopupInquiryResponse topupInquiry(String tid, String bid, String cardNumber, String amount, String reffNo, String prevBalance, String deviceTimestamp, String requestTimestamp, String username, String outletId, String persoReff) {
        Intrinsics.checkNotNullParameter(tid, "tid");
        Intrinsics.checkNotNullParameter(bid, "bid");
        Intrinsics.checkNotNullParameter(cardNumber, "cardNumber");
        Intrinsics.checkNotNullParameter(amount, "amount");
        Intrinsics.checkNotNullParameter(reffNo, "reffNo");
        Intrinsics.checkNotNullParameter(prevBalance, "prevBalance");
        Intrinsics.checkNotNullParameter(deviceTimestamp, "deviceTimestamp");
        Intrinsics.checkNotNullParameter(requestTimestamp, "requestTimestamp");
        Intrinsics.checkNotNullParameter(username, "username");
        Intrinsics.checkNotNullParameter(outletId, "outletId");
        Intrinsics.checkNotNullParameter(persoReff, "persoReff");
        this.logFile.d("MifareTicketing", "topupInquiry called");
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder().permitAll().build());
        try {
            return this.apiUtils.prepaidTopupInquiry(new TopupInquiryRequest(tid, bid, cardNumber, amount, reffNo, prevBalance, deviceTimestamp, requestTimestamp, username, outletId, persoReff));
        } catch (Exception e) {
            this.logFile.e("MifareTicketing", Intrinsics.stringPlus("<-- ", e.getLocalizedMessage()));
            return null;
        }
    }

    @Override
    public TopupConfirmResponse topupConfirm(String cardNumber, String lastBalance, String samReport, String approvalCode, String paymentMethod, String paymentProvider, String transactionId, String reffNo, String paymentNotes, String tid) {
        Intrinsics.checkNotNullParameter(cardNumber, "cardNumber");
        Intrinsics.checkNotNullParameter(lastBalance, "lastBalance");
        Intrinsics.checkNotNullParameter(samReport, "samReport");
        Intrinsics.checkNotNullParameter(approvalCode, "approvalCode");
        Intrinsics.checkNotNullParameter(paymentMethod, "paymentMethod");
        Intrinsics.checkNotNullParameter(paymentProvider, "paymentProvider");
        Intrinsics.checkNotNullParameter(transactionId, "transactionId");
        Intrinsics.checkNotNullParameter(reffNo, "reffNo");
        Intrinsics.checkNotNullParameter(paymentNotes, "paymentNotes");
        Intrinsics.checkNotNullParameter(tid, "tid");
        this.logFile.d("MifareTicketing", "topupConfirm called");
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder().permitAll().build());
        try {
            return this.apiUtils.prepaidTopupConfirm(new TopupConfirmRequest(cardNumber, samReport, lastBalance, paymentMethod, paymentProvider, transactionId, reffNo, approvalCode, paymentNotes, tid));
        } catch (Exception e) {
            this.logFile.e("MifareTicketing", Intrinsics.stringPlus("<-- ", e.getLocalizedMessage()));
            return null;
        }
    }

    @Override
    public RefundPrepaidResponse prepaidRefund(String mid, String tid, String bid, String cardNumber, String amount, String reffNo, String prevBalance, String lastBalance, String samReport, String deviceTimestamp, String requestTimestamp) {
        Intrinsics.checkNotNullParameter(mid, "mid");
        Intrinsics.checkNotNullParameter(tid, "tid");
        Intrinsics.checkNotNullParameter(bid, "bid");
        Intrinsics.checkNotNullParameter(cardNumber, "cardNumber");
        Intrinsics.checkNotNullParameter(amount, "amount");
        Intrinsics.checkNotNullParameter(reffNo, "reffNo");
        Intrinsics.checkNotNullParameter(prevBalance, "prevBalance");
        Intrinsics.checkNotNullParameter(lastBalance, "lastBalance");
        Intrinsics.checkNotNullParameter(samReport, "samReport");
        Intrinsics.checkNotNullParameter(deviceTimestamp, "deviceTimestamp");
        Intrinsics.checkNotNullParameter(requestTimestamp, "requestTimestamp");
        this.logFile.d("MifareTicketing", "prepaidRefund called");
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder().permitAll().build());
        try {
            return this.apiUtils.prepaidRefund(CollectionsKt.listOf(new RefundPrepaidRequest(mid, tid, bid, cardNumber, amount, reffNo, prevBalance, lastBalance, samReport, deviceTimestamp, deviceTimestamp, requestTimestamp)));
        } catch (Exception e) {
            this.logFile.e("MifareTicketing", Intrinsics.stringPlus("<-- ", e.getLocalizedMessage()));
            return null;
        }
    }

    @Override
    public DeductPrepaidResponse prepaidDeduct(String mid, String tid, String bid, String cardNumber, String amount, String reffNo, String prevBalance, String lastBalance, String samReport, String deviceTimestamp, String requestTimestamp) {
        Intrinsics.checkNotNullParameter(mid, "mid");
        Intrinsics.checkNotNullParameter(tid, "tid");
        Intrinsics.checkNotNullParameter(bid, "bid");
        Intrinsics.checkNotNullParameter(cardNumber, "cardNumber");
        Intrinsics.checkNotNullParameter(amount, "amount");
        Intrinsics.checkNotNullParameter(reffNo, "reffNo");
        Intrinsics.checkNotNullParameter(prevBalance, "prevBalance");
        Intrinsics.checkNotNullParameter(lastBalance, "lastBalance");
        Intrinsics.checkNotNullParameter(samReport, "samReport");
        Intrinsics.checkNotNullParameter(deviceTimestamp, "deviceTimestamp");
        Intrinsics.checkNotNullParameter(requestTimestamp, "requestTimestamp");
        this.logFile.d("MifareTicketing", "prepaidDeduct called");
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder().permitAll().build());
        try {
            return this.apiUtils.prepaidDeduct(new DeductPrepaidRequest(mid, tid, bid, cardNumber, amount, reffNo, prevBalance, lastBalance, samReport, deviceTimestamp, requestTimestamp));
        } catch (Exception e) {
            this.logFile.e("MifareTicketing", Intrinsics.stringPlus("<-- ", e.getLocalizedMessage()));
            return null;
        }
    }

    public final String readHostPrepaid() {
        this.logFile.d("MifareTicketing", "readHostPrepaid called");
        String str = "";
        CollectionsKt.listOf("");
        File file = new File(Environment.getExternalStorageDirectory() + "/Download/base_url.txt");
        if (file.exists() && !file.isDirectory()) {
            try {
                for (String str2 : FilesKt.readLines$default(file, null, 1, null)) {
                    if (StringsKt.contains$default((CharSequence) str2, (CharSequence) "HOST_PREPAID", false, 2, (Object) null)) {
                        str = (String) StringsKt.split$default((CharSequence) str2, new String[]{SimpleComparison.EQUAL_TO_OPERATION}, false, 0, 6, (Object) null).get(1);
                    }
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        return str;
    }

    public final String readHostStrapi() {
        this.logFile.d("MifareTicketing", "readHostPrepaid called");
        String str = "";
        CollectionsKt.listOf("");
        File file = new File(Environment.getExternalStorageDirectory() + "/Download/base_url.txt");
        if (file.exists() && !file.isDirectory()) {
            try {
                for (String str2 : FilesKt.readLines$default(file, null, 1, null)) {
                    if (StringsKt.contains$default((CharSequence) str2, (CharSequence) "HOST_STRAPI", false, 2, (Object) null)) {
                        str = (String) StringsKt.split$default((CharSequence) str2, new String[]{SimpleComparison.EQUAL_TO_OPERATION}, false, 0, 6, (Object) null).get(1);
                    }
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        return str;
    }

    @Override
    public void exportLog(Context context, String serialNumber, String gateName, String date, int env) {
        Intrinsics.checkNotNullParameter(context, "context");
        Intrinsics.checkNotNullParameter(serialNumber, "serialNumber");
        Intrinsics.checkNotNullParameter(gateName, "gateName");
        Intrinsics.checkNotNullParameter(date, "date");
        String filePath = new ExportLog(context, serialNumber, gateName, date).getFilePath();
        String logcatFilePath = new ExportLog(context, serialNumber, gateName, date).getLogcatFilePath();
        SftpHelper sftpHelper = new SftpHelper(env);
        try {
            sftpHelper.connect();
            sftpHelper.upload(filePath);
            sftpHelper.upload(logcatFilePath);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void setBaseUrl(String hostTrend, String hostDolan, String hostPrepaid) {
        Intrinsics.checkNotNullParameter(hostTrend, "hostTrend");
        Intrinsics.checkNotNullParameter(hostDolan, "hostDolan");
        Intrinsics.checkNotNullParameter(hostPrepaid, "hostPrepaid");
        deleteContent("base_url");
        createFile("base_url");
        writeFile("base_url", "HOST_TREND=" + hostTrend + "\nHOST_DOLAN=" + hostDolan + "\nHOST_PREPAID=" + hostPrepaid);
    }

    private final String getBankMid(int bankCode) {
        if (bankCode == 55) {
            String str = this.initParameter.get("dki_mid");
            Intrinsics.checkNotNull(str);
            return str;
        }
        if (bankCode == 304) {
            String str2 = this.initParameter.get("mandiri_mid");
            Intrinsics.checkNotNull(str2);
            return str2;
        }
        if (bankCode == 816) {
            String str3 = this.initParameter.get("mandiri_mid");
            Intrinsics.checkNotNull(str3);
            return str3;
        }
        if (bankCode == 560) {
            String str4 = this.initParameter.get("mandiri_mid");
            Intrinsics.checkNotNull(str4);
            return str4;
        }
        if (bankCode != 561) {
            switch (bankCode) {
                case 48:
                    String str5 = this.initParameter.get("mandiri_mid");
                    Intrinsics.checkNotNull(str5);
                    return str5;
                case 49:
                    String str6 = this.initParameter.get("bri_mid");
                    Intrinsics.checkNotNull(str6);
                    return str6;
                case 50:
                    String str7 = this.initParameter.get("bri_mid");
                    Intrinsics.checkNotNull(str7);
                    return str7;
                case 51:
                    String str8 = this.initParameter.get("bni_mid");
                    Intrinsics.checkNotNull(str8);
                    return str8;
                case 52:
                    String str9 = this.initParameter.get("dki_mid");
                    Intrinsics.checkNotNull(str9);
                    return str9;
                case 53:
                    String str10 = this.initParameter.get("bca_mid");
                    Intrinsics.checkNotNull(str10);
                    return str10;
                default:
                    return "Unknown";
            }
        }
        String str11 = this.initParameter.get("mandiri_mid");
        Intrinsics.checkNotNull(str11);
        return str11;
    }

    private final String getBankTid(int bankCode) {
        if (bankCode == 55) {
            String str = this.initParameter.get("dki_tid");
            Intrinsics.checkNotNull(str);
            return str;
        }
        if (bankCode == 304) {
            String str2 = this.initParameter.get("mandiri_tid");
            Intrinsics.checkNotNull(str2);
            return str2;
        }
        if (bankCode == 816) {
            String str3 = this.initParameter.get("mandiri_tid");
            Intrinsics.checkNotNull(str3);
            return str3;
        }
        if (bankCode == 560) {
            String str4 = this.initParameter.get("mandiri_tid");
            Intrinsics.checkNotNull(str4);
            return str4;
        }
        if (bankCode != 561) {
            switch (bankCode) {
                case 48:
                    String str5 = this.initParameter.get("mandiri_tid");
                    Intrinsics.checkNotNull(str5);
                    return str5;
                case 49:
                    String str6 = this.initParameter.get("bri_tid");
                    Intrinsics.checkNotNull(str6);
                    return str6;
                case 50:
                    String str7 = this.initParameter.get("bri_tid");
                    Intrinsics.checkNotNull(str7);
                    return str7;
                case 51:
                    String str8 = this.initParameter.get("bni_tid");
                    Intrinsics.checkNotNull(str8);
                    return str8;
                case 52:
                    String str9 = this.initParameter.get("dki_tid");
                    Intrinsics.checkNotNull(str9);
                    return str9;
                case 53:
                    String str10 = this.initParameter.get("bca_tid");
                    Intrinsics.checkNotNull(str10);
                    return str10;
                default:
                    return "Unknown";
            }
        }
        String str11 = this.initParameter.get("mandiri_tid");
        Intrinsics.checkNotNull(str11);
        return str11;
    }

    public final String validateMifareCard(String cardNumber, String cardUid) {
        Intrinsics.checkNotNullParameter(cardUid, "cardUid");
        this.logFile.d("MifareTicketing", "validateMifare called");
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder().permitAll().build());
        String str = "";
        if (cardNumber != null) {
            String strSubstring = cardNumber.substring(0, 6);
            Intrinsics.checkNotNullExpressionValue(strSubstring, "this as java.lang.String…ing(startIndex, endIndex)");
            ValidationRequest validationRequest = new ValidationRequest(cardNumber, cardUid, strSubstring);
            this.logFile.d("MifareTicketing", Intrinsics.stringPlus("ValidationRequest ", new Gson().toJson(validationRequest)));
            try {
                ValidationCardData validationCardDataValidCardRequest = this.apiUtils.validCardRequest(validationRequest);
                if (validationCardDataValidCardRequest != null) {
                    if (validationCardDataValidCardRequest.isExists()) {
                        if (validationCardDataValidCardRequest.isBlock()) {
                            str = "isBlock";
                        } else {
                            str = validationCardDataValidCardRequest.isSuspect() ? "isSuspect" : "isValid";
                        }
                    }
                    str = str + ',' + validationCardDataValidCardRequest.getDepositAmount() + ',' + validationCardDataValidCardRequest.getCardExpirity() + ',' + validationCardDataValidCardRequest.getCardExtendExpirity();
                } else {
                    this.logFile.d("MifareTicketing", "cardValidationData null");
                }
                this.logFile.d("MifareTicketing", str);
            } catch (Exception e) {
                this.logFile.e("MifareTicketing", Intrinsics.stringPlus("<-- ", e.getLocalizedMessage()));
            }
        }
        return str;
    }

    @Override
    public boolean validateMinExpiryCard(Ticket ticket) {
        String str;
        long j;
        Intrinsics.checkNotNullParameter(ticket, "ticket");
        this.logFile.d("MifareTicketing", "validateMifare called");
        this.logFile.d("validateMinExpiryCard", String.valueOf(new Gson().toJson(ticket)));
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder().permitAll().build());
        long j2 = Long.parseLong(ticket.getCardExpirity());
        this.logFile.d("MifareTicketing", "readHostPrepaid called");
        String mMinExpiryCard = MTGlobalParam.INSTANCE.getMMinExpiryCard();
        CollectionsKt.listOf("");
        boolean z = false;
        boolean z2 = true;
        if (mMinExpiryCard.length() == 0) {
            File file = new File(Environment.getExternalStorageDirectory() + "/Download/base_url.txt");
            if (file.exists() && !file.isDirectory()) {
                try {
                    for (String str2 : FilesKt.readLines$default(file, null, 1, null)) {
                        if (StringsKt.contains$default((CharSequence) str2, (CharSequence) "MIN_EXPIRY_CARD", false, 2, (Object) null)) {
                            List listSplit$default = StringsKt.split$default((CharSequence) str2, new String[]{SimpleComparison.EQUAL_TO_OPERATION}, false, 0, 6, (Object) null);
                            if (listSplit$default.size() > 1) {
                                String str3 = (String) listSplit$default.get(1);
                                try {
                                    MTGlobalParam.INSTANCE.setMMinExpiryCard(str3);
                                    mMinExpiryCard = str3;
                                } catch (IOException e) {
                                    e = e;
                                    mMinExpiryCard = str3;
                                    e.printStackTrace();
                                    if (!Intrinsics.areEqual(mMinExpiryCard, "")) {
                                        return true;
                                    }
                                    str = mMinExpiryCard;
                                    if (TextUtils.isDigitsOnly(str)) {
                                        z2 = false;
                                    }
                                    if (!Intrinsics.areEqual(mMinExpiryCard, "")) {
                                        j = 0;
                                        z = z2;
                                    } else {
                                        j = 0;
                                        z = z2;
                                    }
                                    this.logFile.d("MifareTicketing", Intrinsics.stringPlus("validateMinExpiryCard ", Boolean.valueOf(z)));
                                    this.logFile.d("MifareTicketing", Intrinsics.stringPlus("ticketExpiry ", Long.valueOf(j2)));
                                    this.logFile.d("MifareTicketing", Intrinsics.stringPlus("validExpiry ", Long.valueOf(j)));
                                    return z;
                                }
                            } else {
                                continue;
                            }
                        }
                    }
                } catch (IOException e2) {
                    e = e2;
                }
            }
        }
        if (!Intrinsics.areEqual(mMinExpiryCard, "")) {
            return true;
        }
        str = mMinExpiryCard;
        if (TextUtils.isDigitsOnly(str) && j2 < Long.parseLong(mMinExpiryCard)) {
            z2 = false;
        }
        if (!Intrinsics.areEqual(mMinExpiryCard, "") && TextUtils.isDigitsOnly(str)) {
            j = Long.parseLong(mMinExpiryCard);
            if (j2 >= j) {
            }
            this.logFile.d("MifareTicketing", Intrinsics.stringPlus("validateMinExpiryCard ", Boolean.valueOf(z)));
            this.logFile.d("MifareTicketing", Intrinsics.stringPlus("ticketExpiry ", Long.valueOf(j2)));
            this.logFile.d("MifareTicketing", Intrinsics.stringPlus("validExpiry ", Long.valueOf(j)));
            return z;
        }
        j = 0;
        z = z2;
        this.logFile.d("MifareTicketing", Intrinsics.stringPlus("validateMinExpiryCard ", Boolean.valueOf(z)));
        this.logFile.d("MifareTicketing", Intrinsics.stringPlus("ticketExpiry ", Long.valueOf(j2)));
        this.logFile.d("MifareTicketing", Intrinsics.stringPlus("validExpiry ", Long.valueOf(j)));
        return z;
    }

    public final boolean isNumeric(String toCheck) {
        Intrinsics.checkNotNullParameter(toCheck, "toCheck");
        return new Regex("-?[0-9]+(\\\\.[0-9]+)?").matches(toCheck);
    }

    public final void createFile(String filename) {
        Intrinsics.checkNotNullParameter(filename, ContentDispositionField.PARAM_FILENAME);
        File externalFilesDir = this.mContext.getExternalFilesDir(null);
        if (externalFilesDir != null) {
            externalFilesDir.mkdirs();
        }
        if (new File(Environment.getExternalStorageDirectory() + "/Download/" + filename + ".txt").createNewFile()) {
            System.out.println((Object) "debug_response is created successfully.");
        } else {
            System.out.println((Object) "debug_response already exists.");
            deleteContent(filename);
        }
    }

    public final void writeFile(String filename, String inputText) {
        Intrinsics.checkNotNullParameter(filename, ContentDispositionField.PARAM_FILENAME);
        Intrinsics.checkNotNullParameter(inputText, "inputText");
        File externalFilesDir = this.mContext.getExternalFilesDir(null);
        if (externalFilesDir != null) {
            externalFilesDir.mkdirs();
        }
        FilesKt.writeText$default(new File(Environment.getExternalStorageDirectory() + "/Download/" + filename + ".txt"), inputText, null, 2, null);
    }

    @Override
    public void writeLogFile(String tag, String inputText) {
        Intrinsics.checkNotNullParameter(tag, "tag");
        Intrinsics.checkNotNullParameter(inputText, "inputText");
        this.logFile.d(tag, inputText);
    }

    public final void deleteContent(String filename) {
        Intrinsics.checkNotNullParameter(filename, ContentDispositionField.PARAM_FILENAME);
        PrintWriter printWriter = new PrintWriter(new File(Environment.getExternalStorageDirectory() + "/Download/" + filename + ".txt"));
        printWriter.print("");
        printWriter.close();
    }

    @Override
    public void generateReceiptTopup(final ReceiptBuilder receiptLayout, String text, Drawable bitmapLogo, boolean isBluetooth, float paperWidth) {
        Intrinsics.checkNotNullParameter(text, "text");
        try {
            if (isBluetooth) {
                DeviceConnection deviceConnectionSelectFirstPaired = BluetoothPrintersConnections.selectFirstPaired();
                if (deviceConnectionSelectFirstPaired != null) {
                    EscPosPrinterSize escPosPrinter = new EscPosPrinter(deviceConnectionSelectFirstPaired, HttpStatus.SC_NON_AUTHORITATIVE_INFORMATION, paperWidth, 32);
                    if (bitmapLogo != null) {
                        text = "[C]<img>" + ((Object) PrinterTextParserImg.bitmapToHexadecimalString(escPosPrinter, bitmapLogo)) + "</img>\n" + text;
                    }
                    escPosPrinter.printFormattedText(StringsKt.trimIndent(text));
                    return;
                }
                return;
            }
            InnerPrinterManager.getInstance().bindService(this.mContext, new InnerPrinterCallback() {
                @Override
                protected void onConnected(SunmiPrinterService sunmiPrinterService) {
                    Log.d("Printer : ", "ready");
                    SunmiPrinter sunmiPrinter = new SunmiPrinter();
                    if (sunmiPrinterService != null) {
                        Context context = MifareTicketing.this.mContext;
                        ReceiptBuilder receiptBuilder = receiptLayout;
                        sunmiPrinter.printBitmapReceipt(context, receiptBuilder == null ? null : receiptBuilder.build(), sunmiPrinterService);
                        sunmiPrinter.cutReceipt(sunmiPrinterService);
                    }
                }

                @Override
                protected void onDisconnected() {
                    Log.d("Printer : ", "not ready");
                }
            });
        } catch (Exception e) {
            this.logFile.e("APP", Intrinsics.stringPlus("Can't print ", e.getMessage()));
        }
    }

    @Override
    public TicketingResult getLastResult() {
        return this.mTicketingLibV3.getLastResult();
    }

    @Override
    public void postPersoCardPOS(String name, String regDb, int expirity, int version, int deposit, int minBalance) throws Exception {
        Intrinsics.checkNotNullParameter(name, "name");
        Intrinsics.checkNotNullParameter(regDb, "regDb");
        throw new Exception("Use MifareTicketingV3");
    }
}
