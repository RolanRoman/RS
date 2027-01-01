package io.github.rolanroman.rs;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(RSNativo.class);
        super.onCreate(savedInstanceState);
    }
}
