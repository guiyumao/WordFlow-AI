package com.myapp.myapplication.ui.ai;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.myapp.myapplication.databinding.FragmentAiLearningBinding;

public class AILearningFragment extends Fragment {

    private FragmentAiLearningBinding binding;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAiLearningBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        binding.openStudyClips.setOnClickListener(v -> startActivity(
                com.myapp.myapplication.ui.cinema.ClipCinemaActivity.open(requireContext())));
        binding.planLink.setOnClickListener(v -> startActivity(new Intent(requireContext(),
                com.myapp.myapplication.ui.plan.TodayPlanActivity.class)));
        binding.diagnosisLink.setOnClickListener(v -> startActivity(new Intent(requireContext(),
                com.myapp.myapplication.ui.diagnosis.DiagnosisActivity.class)));
        binding.memory.setOnClickListener(v ->
                startActivity(MemoryActivity.open(requireContext(),"",null)));
        binding.cardAiStory.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), AIStoryActivity.class))
        );
        binding.cardAiDialogue.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), AIDialogueActivity.class))
        );
        binding.cardAiSpeakingCoach.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), AISpeakingCoachActivity.class))
        );
        binding.cardAiSpeaking.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), AISpeakingActivity.class))
        );
        binding.cardAiOcr.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), OcrActivity.class))
        );
        binding.cardAiWriting.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), AIWritingActivity.class))
        );
        binding.cardAiReading.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), AIReadingActivity.class))
        );
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
