package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ElyByLoginFragment extends Fragment {
    public static final String TAG = "ELYBY_LOGIN_FRAGMENT";

    private final Pattern mUsernameValidationPattern;
    private EditText mUsernameEditText;
    private EditText mPasswordEditText;

    public ElyByLoginFragment(){
        super(R.layout.fragment_elyby_login);
        mUsernameValidationPattern = Pattern.compile("^[a-zA-Z0-9_@.\\-+]*$");
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        mUsernameEditText = view.findViewById(R.id.login_edit_email);
        mPasswordEditText = view.findViewById(R.id.login_edit_password);
        view.findViewById(R.id.login_button).setOnClickListener(v -> {
            if(!checkEditText()) {
                Context context = v.getContext();
                Tools.dialog(context, context.getString(R.string.login_error_invalid_username), context.getString(R.string.elyby_login_bad_account));
                return;
            }

            ExtraCore.setValue(ExtraConstants.ELYBY_LOGIN_TODO, new String[]{
                    mUsernameEditText.getText().toString().trim(),
                    mPasswordEditText.getText().toString()
            });

            Tools.swapFragment(requireActivity(), MainMenuFragment.class, MainMenuFragment.TAG, null);
        });
    }

    private boolean checkEditText(){
        String username = mUsernameEditText.getText().toString().trim();
        String password = mPasswordEditText.getText().toString();
        Matcher matcher = mUsernameValidationPattern.matcher(username);
        return !(username.isEmpty()
                || username.length() < 3
                || username.length() > 64
                || !matcher.find()
                || password.isEmpty()
        );
    }
}
