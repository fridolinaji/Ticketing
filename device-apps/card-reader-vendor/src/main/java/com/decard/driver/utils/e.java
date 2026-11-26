package com.decard.driver.utils;

import android.util.Log;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;

public class e {
    public static boolean aA = false;
    public static SimpleDateFormat aB = new SimpleDateFormat("yyyy-MM-dd hh:mm:ss\t");
    public static boolean az = true;

    public static void a(String str, String str2) {
        if (az) {
            if (aA) {
                e("debug_driver_genius_pro_java", "[" + str + "]" + str2);
            } else {
                Log.d("debug_driver_genius_pro_java", "[" + str + "]" + str2);
            }
        }
    }

    public static void b(String str, String str2) {
        if (az) {
            Log.i("debug_driver_genius_pro_java", "[" + str + "]" + str2);
        }
    }

    public static void c(String str) {
        if (az) {
            if (aA) {
                e("debug_driver_genius_pro_java", str);
            } else {
                Log.d("debug_driver_genius_pro_java", str);
            }
        }
    }

    public static void c(String str, String str2) {
        if (az) {
            Log.w("debug_driver_genius_pro_java", "[" + str + "]" + str2);
        }
    }

    public static void d(String str) {
        if (az) {
            Log.e("debug_driver_genius_pro_java", String.valueOf(str));
        }
    }

    public static void d(String str, String str2) {
        if (az) {
            Log.e("debug_driver_genius_pro_java", "[" + str + "]" + str2);
        }
    }

    public static void e(String str, String str2) {
        if (az) {
            Log.d("debug_driver_genius_pro_java", "[" + str + "]" + str2);
        }
    }
}
