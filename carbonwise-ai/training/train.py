
import os
import joblib
import numpy as np
import pandas as pd

from sklearn.ensemble import RandomForestRegressor
from sklearn.metrics import mean_absolute_error, mean_squared_error, r2_score

from preprocessing.data_cleaner import DataCleaner, FeatureEngineer


class CarbonModelTrainer:

    def train_random_forest(self):

        base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

        dataset_path = os.path.join(
            base_dir, "datasets", "carbon_intensity_hourly.csv"
        )

        model_dir = os.path.join(base_dir, "saved_models")
        os.makedirs(model_dir, exist_ok=True)

        print("Loading CarbonWise dataset...")

        if not os.path.exists(dataset_path):
            raise FileNotFoundError(f"Dataset not found: {dataset_path}")

        df = pd.read_csv(dataset_path)

        required_cols = {"timestamp", "intensity", "temperature", "humidity"}
        missing_cols = required_cols - set(df.columns)
        if missing_cols:
            raise ValueError(
                f"Dataset is missing required columns: {sorted(missing_cols)}"
            )

        cleaner = DataCleaner()
        engineer = FeatureEngineer()

        df = cleaner.clean_carbon_data(df)
        missing_hours = int(df["intensity"].isna().sum())
        print(
            f"Hourly grid span: {len(df)} rows "
            f"({len(df) - missing_hours} valid, {missing_hours} missing hours preserved)"
        )
        df = engineer.create_time_features(df)
        df = engineer.create_lag_features(df)
        df = engineer.create_target(df)

        features = [
            "hour", "day_of_week", "month", "is_weekend",
            "temperature", "humidity", "intensity",
            "intensity_lag_1", "intensity_lag_6",
            "intensity_lag_24", "intensity_rolling_6h"
        ]

        df = df.dropna(subset=features + ["target_next_hour"])

        split = int(len(df) * 0.8)

        train_data = df.iloc[:split]
        test_data = df.iloc[split:]

        X_train = train_data[features]
        y_train = train_data["target_next_hour"]

        X_test = test_data[features]
        y_test = test_data["target_next_hour"]

        print("Training Random Forest...")

        model = RandomForestRegressor(
            n_estimators=150,
            max_depth=16,
            min_samples_split=5,
            random_state=42,
            n_jobs=-1
        )

        model.fit(X_train, y_train)

        predictions = model.predict(X_test)

        baseline = test_data["intensity"]

        print("\nCARBONWISE MODEL RESULTS")
        print("-----------------------")
        print("Training rows:", len(train_data))
        print("Testing rows:", len(test_data))
        print("MAE:", round(mean_absolute_error(y_test, predictions), 2))
        print("RMSE:", round(np.sqrt(mean_squared_error(y_test, predictions)), 2))
        print("R2:", round(r2_score(y_test, predictions), 4))
        print("Baseline MAE:", round(mean_absolute_error(y_test, baseline), 2))

        model_path = os.path.join(
            model_dir, "random_forest_carbon.pkl"
        )

        joblib.dump(
            {"model": model, "features": features},
            model_path
        )

        print("\nModel saved successfully:", model_path)


if __name__ == "__main__":

    trainer = CarbonModelTrainer()
    trainer.train_random_forest()
